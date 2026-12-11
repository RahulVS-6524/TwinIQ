"""
TwinIQ Multi-Target Ensemble Trainer & Empirical Calibration Engine.

Trains VotingRegressor ensembles (HistGradientBoosting + RandomForest + Ridge)
on harmonized real-world public datasets, custom uploaded CSV business records,
and PostgreSQL closed-loop ActualOutcome records.
"""

from __future__ import annotations

import json
import os
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple

import joblib
import numpy as np
import pandas as pd
from sklearn.compose import ColumnTransformer
from sklearn.ensemble import HistGradientBoostingRegressor, RandomForestRegressor, VotingRegressor
from sklearn.inspection import permutation_importance
from sklearn.linear_model import Ridge
from sklearn.metrics import mean_absolute_error, mean_squared_error, r2_score
from sklearn.model_selection import train_test_split
from sklearn.pipeline import Pipeline
from sklearn.preprocessing import OneHotEncoder, StandardScaler

from data.fetch_real_datasets import PROCESSED_DIR, build_real_world_corpus, UNIFIED_COLUMNS

AI_ENGINE_ROOT = Path(__file__).resolve().parent.parent
MODELS_DIR = AI_ENGINE_ROOT / "models"
CUSTOM_DATA_DIR = AI_ENGINE_ROOT / "data" / "custom"
CLOSED_LOOP_FILE = PROCESSED_DIR / "closed_loop_outcomes.jsonl"
MODEL_BUNDLE_PATH = MODELS_DIR / "twiniq_ensemble.joblib"
METADATA_PATH = MODELS_DIR / "model_metadata.json"

NUMERIC_FEATURES = [
    "log_baseline_revenue",
    "baseline_profit_margin",
    "baseline_customer_retention",
    "baseline_cac",
    "baseline_efficiency",
    "baseline_risk",
    "price_change_pct",
    "marketing_spend_change_pct",
    "supplier_cost_change_pct",
    "demand_change_pct",
    "price_x_retention",
    "mkt_x_cac",
    "margin_pressure",
    "demand_x_eff",
]

CATEGORICAL_FEATURES = ["industry"]

TARGET_COLS = [
    "target_revenue_change_pct",
    "target_margin_delta_pts",
    "target_retention_delta_pts",
    "target_cac_change_pct",
    "target_efficiency_delta_pts",
    "target_risk_delta_pts",
]


def engineer_features(df: pd.DataFrame) -> pd.DataFrame:
    out = df.copy()
    out["baseline_revenue"] = pd.to_numeric(out["baseline_revenue"], errors="coerce").fillna(1000000.0).clip(lower=1.0)
    out["log_baseline_revenue"] = np.log1p(out["baseline_revenue"])
    for col in [
        "baseline_profit_margin",
        "baseline_customer_retention",
        "baseline_cac",
        "baseline_efficiency",
        "baseline_risk",
        "price_change_pct",
        "marketing_spend_change_pct",
        "supplier_cost_change_pct",
        "demand_change_pct",
    ]:
        out[col] = pd.to_numeric(out[col], errors="coerce").fillna(0.0)

    out["price_x_retention"] = (out["price_change_pct"] * out["baseline_customer_retention"]) / 100.0
    out["mkt_x_cac"] = (out["marketing_spend_change_pct"] * np.log1p(out["baseline_cac"].clip(lower=1.0))) / 10.0
    out["margin_pressure"] = out["supplier_cost_change_pct"] - out["price_change_pct"]
    out["demand_x_eff"] = (out["demand_change_pct"] * out["baseline_efficiency"]) / 100.0
    out["industry"] = out.get("industry", pd.Series(["General Enterprise"] * len(out))).fillna("General Enterprise").astype(str)
    return out


def fetch_postgres_closed_loop_records() -> pd.DataFrame:
    """Pulls real closed-loop ActualOutcome + Scenario + TwinSnapshot rows from PostgreSQL if reachable."""
    db_url = os.getenv("DATABASE_URL")
    pg_host = os.getenv("PGHOST", "localhost")
    pg_port = os.getenv("PGPORT", "5432")
    pg_db = os.getenv("PGDATABASE", "twiniq")
    pg_user = os.getenv("PGUSER", "postgres")
    pg_pass = os.getenv("PGPASSWORD", "postgres")

    try:
        import psycopg2
    except ImportError:
        return pd.DataFrame(columns=UNIFIED_COLUMNS)

    query = """
        SELECT
            COALESCE(b.industry, 'Enterprise') AS industry,
            ts.revenue AS base_rev,
            ts.profit_margin AS base_margin,
            ts.customer_retention AS base_ret,
            ts.customer_acquisition_cost AS base_cac,
            ts.operational_efficiency AS base_eff,
            ts.risk_level AS base_risk,
            COALESCE(sc.price_change_percent, 0) AS price_chg,
            COALESCE(sc.marketing_spend_change_percent, 0) AS mkt_chg,
            COALESCE(sc.supplier_cost_change_percent, 0) AS sup_chg,
            COALESCE(sc.demand_change_percent, 0) AS dem_chg,
            ao.actual_revenue,
            ao.actual_profit_margin,
            ao.actual_customer_retention,
            ao.actual_customer_acquisition_cost,
            ao.actual_operational_efficiency,
            ao.actual_risk_level,
            ao.id AS outcome_id
        FROM actual_outcome ao
        JOIN decision d ON ao.decision_id = d.id
        JOIN scenario sc ON ao.scenario_id = sc.id
        JOIN twin_snapshot ts ON sc.twin_snapshot_id = ts.id
        JOIN businesses b ON ao.business_id = b.id
        WHERE ao.actual_revenue IS NOT NULL AND ts.revenue > 0
    """

    conn = None
    try:
        if db_url:
            conn = psycopg2.connect(db_url, connect_timeout=3)
        else:
            conn = psycopg2.connect(
                host=pg_host, port=pg_port, dbname=pg_db, user=pg_user, password=pg_pass, connect_timeout=3
            )
        rows = pd.read_sql_query(query, conn)
    except Exception:
        return pd.DataFrame(columns=UNIFIED_COLUMNS)
    finally:
        if conn is not None:
            conn.close()

    if rows.empty:
        return pd.DataFrame(columns=UNIFIED_COLUMNS)

    records = []
    for _, r in rows.iterrows():
        base_rev = float(r["base_rev"])
        act_rev = float(r["actual_revenue"])
        rev_chg = float(np.clip(((act_rev / max(base_rev, 1.0)) - 1.0) * 100.0, -60.0, 90.0))

        base_m = float(r["base_margin"] or 15.0)
        act_m = float(r["actual_profit_margin"] if pd.notna(r["actual_profit_margin"]) else base_m)

        base_ret = float(r["base_ret"] or 80.0)
        act_ret = float(r["actual_customer_retention"] if pd.notna(r["actual_customer_retention"]) else base_ret)

        base_cac = float(r["base_cac"] or 500.0)
        act_cac = float(r["actual_customer_acquisition_cost"] if pd.notna(r["actual_customer_acquisition_cost"]) else base_cac)
        cac_chg = float(np.clip(((act_cac / max(base_cac, 1.0)) - 1.0) * 100.0, -60.0, 90.0))

        base_eff = float(r["base_eff"] or 75.0)
        act_eff = float(r["actual_operational_efficiency"] if pd.notna(r["actual_operational_efficiency"]) else base_eff)

        base_risk = float(r["base_risk"] or 30.0)
        act_risk = float(r["actual_risk_level"] if pd.notna(r["actual_risk_level"]) else base_risk)

        records.append({
            "source_dataset": "postgres_actual_outcomes",
            "industry": str(r["industry"]),
            "period_label": f"Outcome #{int(r['outcome_id'])}",
            "baseline_revenue": base_rev,
            "baseline_profit_margin": base_m,
            "baseline_customer_retention": base_ret,
            "baseline_cac": base_cac,
            "baseline_efficiency": base_eff,
            "baseline_risk": base_risk,
            "price_change_pct": float(r["price_chg"]),
            "marketing_spend_change_pct": float(r["mkt_chg"]),
            "supplier_cost_change_pct": float(r["sup_chg"]),
            "demand_change_pct": float(r["dem_chg"]),
            "target_revenue_change_pct": round(rev_chg, 2),
            "target_margin_delta_pts": round(act_m - base_m, 2),
            "target_retention_delta_pts": round(act_ret - base_ret, 2),
            "target_cac_change_pct": round(cac_chg, 2),
            "target_efficiency_delta_pts": round(act_eff - base_eff, 2),
            "target_risk_delta_pts": round(act_risk - base_risk, 2),
            "sample_weight": 5.0,
        })
    return pd.DataFrame(records, columns=UNIFIED_COLUMNS)


def load_local_closed_loop_records() -> pd.DataFrame:
    if not CLOSED_LOOP_FILE.exists():
        return pd.DataFrame(columns=UNIFIED_COLUMNS)
    rows = []
    for line in CLOSED_LOOP_FILE.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if not line:
            continue
        try:
            rows.append(json.loads(line))
        except json.JSONDecodeError:
            continue
    if not rows:
        return pd.DataFrame(columns=UNIFIED_COLUMNS)
    return pd.DataFrame(rows, columns=UNIFIED_COLUMNS)


def parse_uploaded_csv_to_records(csv_path: Path, industry_override: Optional[str] = None) -> pd.DataFrame:
    """
    Flexible real-world CSV harmonizer:
    Supports:
      1) Already harmonized TwinIQ training CSV (contains target_revenue_change_pct etc.)
      2) TwinIQ time-series metric CSV (Revenue, ProfitMargin, CustomerRetention, CustomerAcquisitionCost, OperationalEfficiency, [PriceChange, MarketingChange, SupplierCostChange, DemandChange])
      3) Commercial Sales/Order CSV (Sales, Profit, Quantity, Discount, Order Date)
    """
    df = pd.read_csv(csv_path)
    df.columns = [c.strip() for c in df.columns]
    lower_map = {c.lower().replace(" ", "").replace("_", ""): c for c in df.columns}

    # Case 1: Already unified schema
    if set(UNIFIED_COLUMNS[:14]).issubset(set(df.columns)):
        out = df.copy()
        for col in UNIFIED_COLUMNS:
            if col not in out.columns:
                out[col] = 0.0 if col != "sample_weight" else 2.5
        return out[UNIFIED_COLUMNS]

    # Case 3: Order-level commercial CSV (Sales, Profit, ...)
    if {"sales", "profit"}.issubset(lower_map.keys()) and ("orderdate" in lower_map or "date" in lower_map):
        date_col = lower_map.get("orderdate") or lower_map.get("date")
        sales_col = lower_map["sales"]
        profit_col = lower_map["profit"]
        qty_col = lower_map.get("quantity")
        disc_col = lower_map.get("discount")

        temp = df.copy()
        temp["_dt"] = pd.to_datetime(temp[date_col], errors="coerce")
        temp = temp.dropna(subset=["_dt", sales_col, profit_col])
        temp["_sales"] = pd.to_numeric(temp[sales_col], errors="coerce").fillna(0.0)
        temp["_profit"] = pd.to_numeric(temp[profit_col], errors="coerce").fillna(0.0)
        temp["_qty"] = pd.to_numeric(temp[qty_col], errors="coerce").fillna(1.0) if qty_col else 1.0
        temp["_disc"] = pd.to_numeric(temp[disc_col], errors="coerce").fillna(0.0) if disc_col else 0.0
        temp = temp[temp["_sales"] > 0]
        temp["_period"] = temp["_dt"].dt.to_period("M")

        agg = (
            temp.groupby("_period", as_index=False)
            .agg(
                revenue=("_sales", "sum"),
                profit=("_profit", "sum"),
                qty=("_qty", "sum"),
                avg_disc=("_disc", "mean"),
                loss_rate=("_profit", lambda s: float((s < 0).mean())),
            )
            .sort_values("_period")
            .reset_index(drop=True)
        )
        rows = []
        for i in range(1, len(agg)):
            p0, p1 = agg.iloc[i - 1], agg.iloc[i]
            m0 = float(np.clip((p0["profit"] / max(p0["revenue"], 1.0)) * 100.0, -25, 65))
            m1 = float(np.clip((p1["profit"] / max(p1["revenue"], 1.0)) * 100.0, -25, 65))
            r0 = max(1.0 - float(p0["avg_disc"]), 0.2)
            r1 = max(1.0 - float(p1["avg_disc"]), 0.2)
            price_chg = float(np.clip(((r1 / r0) - 1.0) * 100.0, -35, 35))
            dem_chg = float(np.clip(((p1["qty"] / max(p0["qty"], 1.0)) - 1.0) * 100.0, -45, 60))
            cogs0 = max(float(p0["revenue"] - p0["profit"]), 1.0) / max(float(p0["qty"]), 1.0)
            cogs1 = max(float(p1["revenue"] - p1["profit"]), 1.0) / max(float(p1["qty"]), 1.0)
            sup_chg = float(np.clip(((cogs1 / max(cogs0, 1.0)) - 1.0) * 100.0, -40, 40))
            eff0 = float(np.clip(90.0 - p0["loss_rate"] * 45.0, 35, 98))
            eff1 = float(np.clip(90.0 - p1["loss_rate"] * 45.0, 35, 98))
            risk0 = float(np.clip(18.0 + p0["loss_rate"] * 60.0, 5, 90))
            risk1 = float(np.clip(18.0 + p1["loss_rate"] * 60.0, 5, 90))
            rows.append({
                "source_dataset": f"custom_csv:{csv_path.name}",
                "industry": industry_override or "Custom Uploaded Enterprise",
                "period_label": str(p1["_period"]),
                "baseline_revenue": round(float(p0["revenue"]), 2),
                "baseline_profit_margin": round(m0, 2),
                "baseline_customer_retention": 82.0,
                "baseline_cac": 600.0,
                "baseline_efficiency": round(eff0, 2),
                "baseline_risk": round(risk0, 2),
                "price_change_pct": round(price_chg, 2),
                "marketing_spend_change_pct": 0.0,
                "supplier_cost_change_pct": round(sup_chg, 2),
                "demand_change_pct": round(dem_chg, 2),
                "target_revenue_change_pct": round(float(np.clip(((p1["revenue"] / max(p0["revenue"], 1.0)) - 1.0) * 100.0, -60, 90)), 2),
                "target_margin_delta_pts": round(m1 - m0, 2),
                "target_retention_delta_pts": 0.0,
                "target_cac_change_pct": 0.0,
                "target_efficiency_delta_pts": round(eff1 - eff0, 2),
                "target_risk_delta_pts": round(risk1 - risk0, 2),
                "sample_weight": 3.0,
            })
        return pd.DataFrame(rows, columns=UNIFIED_COLUMNS)

    # Case 2: TwinIQ sequential business KPI CSV (Revenue, ProfitMargin, ...)
    if "revenue" in lower_map and ("profitmargin" in lower_map or "margin" in lower_map):
        rev_c = lower_map["revenue"]
        mar_c = lower_map.get("profitmargin") or lower_map.get("margin")
        ret_c = lower_map.get("customerretention") or lower_map.get("retention")
        cac_c = lower_map.get("customeracquisitioncost") or lower_map.get("cac")
        eff_c = lower_map.get("operationalefficiency") or lower_map.get("efficiency")
        risk_c = lower_map.get("risklevel") or lower_map.get("risk")
        price_c = lower_map.get("pricechangepercent") or lower_map.get("pricechange")
        mkt_c = lower_map.get("marketingspendchangepercent") or lower_map.get("marketingchange")
        sup_c = lower_map.get("suppliercostchangepercent") or lower_map.get("suppliercostchange")
        dem_c = lower_map.get("demandchangepercent") or lower_map.get("demandchange")

        rows = []
        for i in range(1, len(df)):
            r0, r1 = df.iloc[i - 1], df.iloc[i]
            rev0 = float(pd.to_numeric(r0[rev_c], errors="coerce") or 0.0)
            rev1 = float(pd.to_numeric(r1[rev_c], errors="coerce") or 0.0)
            if rev0 <= 0 or rev1 <= 0:
                continue
            m0 = float(pd.to_numeric(r0[mar_c], errors="coerce") or 15.0)
            m1 = float(pd.to_numeric(r1[mar_c], errors="coerce") or 15.0)
            ret0 = float(pd.to_numeric(r0[ret_c], errors="coerce") or 80.0) if ret_c else 80.0
            ret1 = float(pd.to_numeric(r1[ret_c], errors="coerce") or 80.0) if ret_c else 80.0
            cac0 = float(pd.to_numeric(r0[cac_c], errors="coerce") or 600.0) if cac_c else 600.0
            cac1 = float(pd.to_numeric(r1[cac_c], errors="coerce") or 600.0) if cac_c else 600.0
            eff0 = float(pd.to_numeric(r0[eff_c], errors="coerce") or 75.0) if eff_c else 75.0
            eff1 = float(pd.to_numeric(r1[eff_c], errors="coerce") or 75.0) if eff_c else 75.0
            risk0 = float(pd.to_numeric(r0[risk_c], errors="coerce") or 28.0) if risk_c else 28.0
            risk1 = float(pd.to_numeric(r1[risk_c], errors="coerce") or 28.0) if risk_c else 28.0

            p_chg = float(pd.to_numeric(r1[price_c], errors="coerce") or 0.0) if price_c else 0.0
            mk_chg = float(pd.to_numeric(r1[mkt_c], errors="coerce") or 0.0) if mkt_c else 0.0
            sp_chg = float(pd.to_numeric(r1[sup_c], errors="coerce") or 0.0) if sup_c else 0.0
            dm_chg = float(pd.to_numeric(r1[dem_c], errors="coerce") or ((rev1 / rev0) - 1.0) * 100.0) if dem_c else float(np.clip(((rev1 / rev0) - 1.0) * 100.0, -40, 50))

            rows.append({
                "source_dataset": f"custom_csv:{csv_path.name}",
                "industry": industry_override or "Custom Uploaded Enterprise",
                "period_label": f"Period {i}->{i+1}",
                "baseline_revenue": rev0,
                "baseline_profit_margin": m0,
                "baseline_customer_retention": ret0,
                "baseline_cac": cac0,
                "baseline_efficiency": eff0,
                "baseline_risk": risk0,
                "price_change_pct": p_chg,
                "marketing_spend_change_pct": mk_chg,
                "supplier_cost_change_pct": sp_chg,
                "demand_change_pct": dm_chg,
                "target_revenue_change_pct": round(float(np.clip(((rev1 / rev0) - 1.0) * 100.0, -60, 90)), 2),
                "target_margin_delta_pts": round(m1 - m0, 2),
                "target_retention_delta_pts": round(ret1 - ret0, 2),
                "target_cac_change_pct": round(float(np.clip(((cac1 / max(cac0, 1.0)) - 1.0) * 100.0, -55, 80)), 2),
                "target_efficiency_delta_pts": round(eff1 - eff0, 2),
                "target_risk_delta_pts": round(risk1 - risk0, 2),
                "sample_weight": 3.0,
            })
        return pd.DataFrame(rows, columns=UNIFIED_COLUMNS)

    return pd.DataFrame(columns=UNIFIED_COLUMNS)


def load_all_custom_csvs() -> pd.DataFrame:
    CUSTOM_DATA_DIR.mkdir(parents=True, exist_ok=True)
    frames = []
    for path in sorted(CUSTOM_DATA_DIR.glob("*.csv")):
        parsed = parse_uploaded_csv_to_records(path)
        if not parsed.empty:
            frames.append(parsed)
    if not frames:
        return pd.DataFrame(columns=UNIFIED_COLUMNS)
    return pd.concat(frames, ignore_index=True)


def _build_pipeline() -> Pipeline:
    preprocessor = ColumnTransformer(
        transformers=[
            ("num", StandardScaler(), NUMERIC_FEATURES),
            ("cat", OneHotEncoder(handle_unknown="ignore", sparse_output=False), CATEGORICAL_FEATURES),
        ]
    )
    ensemble = VotingRegressor(
        estimators=[
            ("hgb", HistGradientBoostingRegressor(max_iter=200, learning_rate=0.06, max_depth=6, l2_regularization=1.2, random_state=42)),
            ("rf", RandomForestRegressor(n_estimators=160, max_depth=10, min_samples_leaf=3, random_state=42, n_jobs=1)),
            ("ridge", Ridge(alpha=6.0)),
        ],
        weights=[0.45, 0.35, 0.20],
    )
    return Pipeline(steps=[("prep", preprocessor), ("model", ensemble)])


def train_and_save_models(force_download: bool = False) -> Dict[str, Any]:
    MODELS_DIR.mkdir(parents=True, exist_ok=True)
    CUSTOM_DATA_DIR.mkdir(parents=True, exist_ok=True)

    corpus_csv = PROCESSED_DIR / "real_world_training_records.csv"
    if not corpus_csv.exists() or force_download:
        registry = build_real_world_corpus(force_download=force_download)
    else:
        reg_path = PROCESSED_DIR / "dataset_registry.json"
        registry = json.loads(reg_path.read_text(encoding="utf-8")) if reg_path.exists() else {}

    df_public = pd.read_csv(corpus_csv) if corpus_csv.exists() else pd.DataFrame(columns=UNIFIED_COLUMNS)
    df_custom = load_all_custom_csvs()
    df_pg = fetch_postgres_closed_loop_records()
    df_local_loop = load_local_closed_loop_records()

    combined = pd.concat([df_public, df_custom, df_pg, df_local_loop], ignore_index=True)
    combined = combined.dropna(subset=["baseline_revenue"] + TARGET_COLS).reset_index(drop=True)

    if len(combined) < 25:
        raise ValueError(f"Insufficient real-world training records ({len(combined)}). Need at least 25.")

    feat_df = engineer_features(combined)
    X = feat_df[NUMERIC_FEATURES + CATEGORICAL_FEATURES]
    weights = pd.to_numeric(combined.get("sample_weight", 1.0), errors="coerce").fillna(1.0).to_numpy()

    # Split 80/20 stratified by source dataset when possible
    strat = combined["source_dataset"].astype(str)
    can_strat = strat.value_counts().min() >= 2
    idx = np.arange(len(combined))
    train_idx, test_idx = train_test_split(
        idx, test_size=0.20, random_state=42, stratify=strat if can_strat else None
    )

    X_train, X_test = X.iloc[train_idx], X.iloc[test_idx]
    w_train = weights[train_idx]

    models: Dict[str, Pipeline] = {}
    metrics: Dict[str, Dict[str, float]] = {}
    residual_stds: Dict[str, float] = {}
    feature_importances: Dict[str, float] = {}

    for target in TARGET_COLS:
        y = pd.to_numeric(combined[target], errors="coerce").fillna(0.0).to_numpy()
        y_train, y_test = y[train_idx], y[test_idx]

        # Fit evaluation model on 80% split
        eval_pipe = _build_pipeline()
        eval_pipe.fit(X_train, y_train, model__sample_weight=w_train)
        preds = eval_pipe.predict(X_test)
        residuals = y_test - preds

        rmse = float(np.sqrt(mean_squared_error(y_test, preds)))
        mae = float(mean_absolute_error(y_test, preds))
        r2 = float(r2_score(y_test, preds))
        res_std = float(max(np.std(residuals), 0.5))

        metrics[target] = {
            "r2": round(r2, 4),
            "rmse": round(rmse, 4),
            "mae": round(mae, 4),
            "residual_std": round(res_std, 4),
            "train_samples": int(len(train_idx)),
            "test_samples": int(len(test_idx)),
        }
        residual_stds[target] = res_std

        # Compute permutation importance for primary revenue & margin models
        if target == "target_revenue_change_pct":
            perm = permutation_importance(eval_pipe, X_test, y_test, n_repeats=6, random_state=42, n_jobs=1)
            raw_imp = {
                col: max(0.0, float(imp))
                for col, imp in zip(NUMERIC_FEATURES + CATEGORICAL_FEATURES, perm.importances_mean)
            }
            total_imp = sum(raw_imp.values()) or 1.0
            feature_importances = {
                k: round((v / total_imp) * 100.0, 2)
                for k, v in sorted(raw_imp.items(), key=lambda item: item[1], reverse=True)
            }

        # Refit production model on 100% of real-world records
        prod_pipe = _build_pipeline()
        prod_pipe.fit(X, y, model__sample_weight=weights)
        models[target] = prod_pipe

    source_counts = combined["source_dataset"].value_counts().to_dict()
    version = datetime.now(timezone.utc).strftime("TwinML-v%Y.%m.%d-%H%M%S")

    metadata: Dict[str, Any] = {
        "model_version": version,
        "trained_at": datetime.now(timezone.utc).isoformat(),
        "algorithm": "Multi-Target Ensemble (HistGradientBoosting + RandomForest + Ridge)",
        "total_records": int(len(combined)),
        "source_breakdown": {str(k): int(v) for k, v in source_counts.items()},
        "custom_csv_files": [p.name for p in sorted(CUSTOM_DATA_DIR.glob("*.csv"))],
        "closed_loop_db_records": int(len(df_pg) + len(df_local_loop)),
        "targets": metrics,
        "feature_importances_pct": feature_importances,
        "dataset_registry": registry,
    }

    bundle = {
        "models": models,
        "residual_stds": residual_stds,
        "metadata": metadata,
    }
    joblib.dump(bundle, MODEL_BUNDLE_PATH)
    METADATA_PATH.write_text(json.dumps(metadata, indent=2), encoding="utf-8")
    return metadata


if __name__ == "__main__":
    meta = train_and_save_models(force_download=False)
    print(json.dumps({
        "model_version": meta["model_version"],
        "total_records": meta["total_records"],
        "source_breakdown": meta["source_breakdown"],
        "targets": meta["targets"],
    }, indent=2))
