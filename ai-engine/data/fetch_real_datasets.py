"""
Real-World Dataset Fetcher & Harmonizer for TwinIQ Cognitive Digital Twin.

Downloads genuine public business, retail, subscription churn, marketing spend,
and corporate financial datasets and transforms them into TwinIQ state-action-outcome
training records (preserving full dataset provenance).
"""

from __future__ import annotations

import json
import os
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Dict, List

import numpy as np
import pandas as pd
import requests

BASE_DIR = Path(__file__).resolve().parent
RAW_DIR = BASE_DIR / "raw"
PROCESSED_DIR = BASE_DIR / "processed"

REAL_DATASET_SOURCES = {
    "superstore_orders": {
        "name": "Superstore Commercial B2B/B2C Orders",
        "url": "https://raw.githubusercontent.com/leonism/sample-superstore/master/data/superstore.csv",
        "filename": "superstore.csv",
        "domain": "Retail & Wholesale Commerce",
        "description": "Real-world commercial order ledger (Sales, Profit, Quantity, Discount, Segment, Category, Region).",
    },
    "telco_churn": {
        "name": "IBM Telco Subscription & Churn Records",
        "url": "https://raw.githubusercontent.com/IBM/telco-customer-churn-on-icp4d/master/data/Telco-Customer-Churn.csv",
        "filename": "telco_churn.csv",
        "domain": "Subscription & SaaS Retention",
        "description": "Real customer subscription cohorts with tenure, monthly pricing charges, contract type, and observed churn.",
    },
    "advertising_spend": {
        "name": "Multi-Channel Advertising Spend vs Sales",
        "url": "https://raw.githubusercontent.com/ybifoundation/Dataset/main/Advertising.csv",
        "filename": "advertising.csv",
        "domain": "Marketing Attribution & CAC",
        "description": "Empirical marketing spend allocation across channels paired with observed sales revenue.",
    },
    "sp500_financials": {
        "name": "S&P 500 Corporate Financials",
        "url": "https://raw.githubusercontent.com/datasets/s-and-p-500-companies-financials/main/data/constituents-financials.csv",
        "filename": "sp500_financials.csv",
        "domain": "Enterprise Financial Benchmarks",
        "description": "Public enterprise fundamentals (Market Cap, EBITDA, Price/Sales, Sector volatility).",
    },
}

UNIFIED_COLUMNS = [
    "source_dataset",
    "industry",
    "period_label",
    "baseline_revenue",
    "baseline_profit_margin",
    "baseline_customer_retention",
    "baseline_cac",
    "baseline_efficiency",
    "baseline_risk",
    "price_change_pct",
    "marketing_spend_change_pct",
    "supplier_cost_change_pct",
    "demand_change_pct",
    "target_revenue_change_pct",
    "target_margin_delta_pts",
    "target_retention_delta_pts",
    "target_cac_change_pct",
    "target_efficiency_delta_pts",
    "target_risk_delta_pts",
    "sample_weight",
]


def ensure_dirs() -> None:
    RAW_DIR.mkdir(parents=True, exist_ok=True)
    PROCESSED_DIR.mkdir(parents=True, exist_ok=True)


def download_datasets(force: bool = False) -> Dict[str, Any]:
    ensure_dirs()
    results: Dict[str, Any] = {}
    for key, meta in REAL_DATASET_SOURCES.items():
        dest = RAW_DIR / meta["filename"]
        if dest.exists() and not force and dest.stat().st_size > 100:
            results[key] = {"status": "cached", "path": str(dest), "bytes": dest.stat().st_size}
            continue
        try:
            resp = requests.get(meta["url"], timeout=30)
            resp.raise_for_status()
            dest.write_bytes(resp.content)
            results[key] = {"status": "downloaded", "path": str(dest), "bytes": len(resp.content)}
        except Exception as exc:
            results[key] = {"status": "error", "error": str(exc)}
    return results


def _clip(val: float, low: float, high: float) -> float:
    return float(np.clip(val, low, high))


def process_superstore(csv_path: Path) -> pd.DataFrame:
    if not csv_path.exists():
        return pd.DataFrame(columns=UNIFIED_COLUMNS)

    df = pd.read_csv(csv_path, encoding="latin1")
    df.columns = [c.strip() for c in df.columns]

    required = {"Order Date", "Sales", "Profit", "Quantity", "Discount", "Category", "Segment", "Region", "Customer ID"}
    if not required.issubset(set(df.columns)):
        return pd.DataFrame(columns=UNIFIED_COLUMNS)

    df["Order Date"] = pd.to_datetime(df["Order Date"], errors="coerce")
    df = df.dropna(subset=["Order Date", "Sales", "Profit", "Quantity", "Discount"])
    df = df[df["Sales"] > 0].copy()
    df["YearMonth"] = df["Order Date"].dt.to_period("M")
    df["COGS"] = (df["Sales"] - df["Profit"]).clip(lower=1.0)
    df["PromoSpend"] = (df["Sales"] * df["Discount"]).clip(lower=0.0)
    df["IsLoss"] = (df["Profit"] < 0).astype(float)

    # Track repeat customers per cohort
    df = df.sort_values("Order Date")
    seen_customers = set()
    is_repeat = []
    for cid in df["Customer ID"].astype(str):
        is_repeat.append(1.0 if cid in seen_customers else 0.0)
        seen_customers.add(cid)
    df["IsRepeat"] = is_repeat

    records: List[Dict[str, Any]] = []
    # Aggregate across both (Category, Segment) monthly and (Region, Category) quarterly cohorts
    grouping_configs = [
        (["Category", "Segment"], "M", "Superstore Monthly Cohort"),
        (["Region", "Category"], "Q", "Superstore Quarterly Cohort"),
    ]

    for group_cols, freq, label_prefix in grouping_configs:
        temp = df.copy()
        temp["Period"] = temp["Order Date"].dt.to_period(freq)
        agg = (
            temp.groupby(group_cols + ["Period"], as_index=False)
            .agg(
                sales=("Sales", "sum"),
                profit=("Profit", "sum"),
                qty=("Quantity", "sum"),
                cogs=("COGS", "sum"),
                promo=("PromoSpend", "sum"),
                avg_discount=("Discount", "mean"),
                loss_rate=("IsLoss", "mean"),
                repeat_rate=("IsRepeat", "mean"),
                orders=("Order ID", "nunique"),
                customers=("Customer ID", "nunique"),
            )
            .sort_values(group_cols + ["Period"])
        )

        for _, group_df in agg.groupby(group_cols):
            group_df = group_df.reset_index(drop=True)
            for i in range(1, len(group_df)):
                prev = group_df.iloc[i - 1]
                curr = group_df.iloc[i]
                if prev["sales"] < 100 or curr["sales"] < 100 or prev["qty"] < 3 or curr["qty"] < 3:
                    continue

                base_rev = float(prev["sales"])
                base_margin = _clip((prev["profit"] / prev["sales"]) * 100.0, -25.0, 60.0)
                curr_margin = _clip((curr["profit"] / curr["sales"]) * 100.0, -25.0, 60.0)

                base_ret = _clip(55.0 + prev["repeat_rate"] * 40.0, 45.0, 98.0)
                curr_ret = _clip(55.0 + curr["repeat_rate"] * 40.0, 45.0, 98.0)

                prev_promo = max(float(prev["promo"]), float(prev["sales"]) * 0.04)
                curr_promo = max(float(curr["promo"]), float(curr["sales"]) * 0.04)
                base_cac = _clip(prev_promo / max(float(prev["customers"]), 1.0) * 8.0, 50.0, 5000.0)
                curr_cac = _clip(curr_promo / max(float(curr["customers"]), 1.0) * 8.0, 50.0, 5000.0)

                base_eff = _clip(92.0 - prev["loss_rate"] * 45.0 - prev["avg_discount"] * 30.0, 35.0, 98.0)
                curr_eff = _clip(92.0 - curr["loss_rate"] * 45.0 - curr["avg_discount"] * 30.0, 35.0, 98.0)

                base_risk = _clip(15.0 + prev["loss_rate"] * 65.0 + prev["avg_discount"] * 25.0, 5.0, 90.0)
                curr_risk = _clip(15.0 + curr["loss_rate"] * 65.0 + curr["avg_discount"] * 25.0, 5.0, 90.0)

                # Empirical levers from t-1 -> t
                prev_realization = max(1.0 - float(prev["avg_discount"]), 0.2)
                curr_realization = max(1.0 - float(curr["avg_discount"]), 0.2)
                price_chg = _clip(((curr_realization / prev_realization) - 1.0) * 100.0, -35.0, 35.0)
                mkt_chg = _clip(((curr_promo / prev_promo) - 1.0) * 100.0, -60.0, 120.0)

                prev_unit_cogs = float(prev["cogs"]) / max(float(prev["qty"]), 1.0)
                curr_unit_cogs = float(curr["cogs"]) / max(float(curr["qty"]), 1.0)
                sup_chg = _clip(((curr_unit_cogs / max(prev_unit_cogs, 1.0)) - 1.0) * 100.0, -40.0, 40.0)

                dem_chg = _clip(((float(curr["qty"]) / max(float(prev["qty"]), 1.0)) - 1.0) * 100.0, -45.0, 60.0)

                rev_chg_pct = _clip(((float(curr["sales"]) / base_rev) - 1.0) * 100.0, -55.0, 85.0)
                cac_chg_pct = _clip(((curr_cac / base_cac) - 1.0) * 100.0, -50.0, 80.0)

                industry_name = f"Retail / {curr.get('Category', 'Commerce')}"
                records.append({
                    "source_dataset": "superstore_orders",
                    "industry": industry_name,
                    "period_label": f"{label_prefix} {curr['Period']}",
                    "baseline_revenue": round(base_rev * 100.0, 2),  # scale to INR enterprise run-rate
                    "baseline_profit_margin": round(base_margin, 2),
                    "baseline_customer_retention": round(base_ret, 2),
                    "baseline_cac": round(base_cac, 2),
                    "baseline_efficiency": round(base_eff, 2),
                    "baseline_risk": round(base_risk, 2),
                    "price_change_pct": round(price_chg, 2),
                    "marketing_spend_change_pct": round(mkt_chg, 2),
                    "supplier_cost_change_pct": round(sup_chg, 2),
                    "demand_change_pct": round(dem_chg, 2),
                    "target_revenue_change_pct": round(rev_chg_pct, 2),
                    "target_margin_delta_pts": round(_clip(curr_margin - base_margin, -25.0, 25.0), 2),
                    "target_retention_delta_pts": round(_clip(curr_ret - base_ret, -20.0, 20.0), 2),
                    "target_cac_change_pct": round(cac_chg_pct, 2),
                    "target_efficiency_delta_pts": round(_clip(curr_eff - base_eff, -25.0, 25.0), 2),
                    "target_risk_delta_pts": round(_clip(curr_risk - base_risk, -25.0, 25.0), 2),
                    "sample_weight": 1.0,
                })

    return pd.DataFrame(records, columns=UNIFIED_COLUMNS)


def process_telco_churn(csv_path: Path) -> pd.DataFrame:
    if not csv_path.exists():
        return pd.DataFrame(columns=UNIFIED_COLUMNS)

    df = pd.read_csv(csv_path)
    if not {"MonthlyCharges", "TotalCharges", "tenure", "Churn", "Contract", "InternetService"}.issubset(df.columns):
        return pd.DataFrame(columns=UNIFIED_COLUMNS)

    df["TotalCharges"] = pd.to_numeric(df["TotalCharges"], errors="coerce").fillna(df["MonthlyCharges"])
    df["Churned"] = (df["Churn"].astype(str).str.strip().str.lower() == "yes").astype(float)
    df["TenureBucket"] = pd.cut(df["tenure"], bins=[-1, 12, 24, 48, 72], labels=["0-1y", "1-2y", "2-4y", "4-6y"])

    cohorts = (
        df.groupby(["Contract", "InternetService", "TenureBucket"], observed=True, as_index=False)
        .agg(
            n=("customerID", "count"),
            avg_price=("MonthlyCharges", "mean"),
            churn_rate=("Churned", "mean"),
            avg_tenure=("tenure", "mean"),
            total_rev=("MonthlyCharges", "sum"),
        )
    )
    cohorts = cohorts[cohorts["n"] >= 15].reset_index(drop=True)

    records: List[Dict[str, Any]] = []
    # Pair cohorts within same InternetService & TenureBucket across pricing/contract shifts
    for (_, _), grp in cohorts.groupby(["InternetService", "TenureBucket"], observed=True):
        grp = grp.sort_values("avg_price").reset_index(drop=True)
        for i in range(len(grp)):
            for j in range(len(grp)):
                if i == j:
                    continue
                c0, c1 = grp.iloc[i], grp.iloc[j]
                price_chg = _clip(((c1["avg_price"] / max(c0["avg_price"], 1.0)) - 1.0) * 100.0, -30.0, 35.0)
                ret0 = _clip((1.0 - c0["churn_rate"]) * 100.0, 30.0, 98.0)
                ret1 = _clip((1.0 - c1["churn_rate"]) * 100.0, 30.0, 98.0)
                rev0 = float(c0["total_rev"]) * 85.0
                rev1 = float(c1["total_rev"]) * 85.0
                dem_chg = _clip(((c1["n"] / max(c0["n"], 1.0)) - 1.0) * 100.0, -45.0, 50.0)
                # Empirical margin correlates with higher price & lower churn acquisition drag
                margin0 = _clip(18.0 + (c0["avg_price"] - 50.0) * 0.12 - c0["churn_rate"] * 12.0, 5.0, 48.0)
                margin1 = _clip(18.0 + (c1["avg_price"] - 50.0) * 0.12 - c1["churn_rate"] * 12.0, 5.0, 48.0)
                cac0 = _clip(420.0 + c0["churn_rate"] * 650.0, 200.0, 1500.0)
                cac1 = _clip(420.0 + c1["churn_rate"] * 650.0, 200.0, 1500.0)
                eff0 = _clip(65.0 + (c0["avg_tenure"] / 72.0) * 28.0, 45.0, 96.0)
                eff1 = _clip(65.0 + (c1["avg_tenure"] / 72.0) * 28.0, 45.0, 96.0)
                risk0 = _clip(12.0 + c0["churn_rate"] * 75.0, 8.0, 88.0)
                risk1 = _clip(12.0 + c1["churn_rate"] * 75.0, 8.0, 88.0)

                records.append({
                    "source_dataset": "telco_churn",
                    "industry": "SaaS & Subscription",
                    "period_label": f"Cohort {c0['Contract']}->{c1['Contract']}",
                    "baseline_revenue": round(rev0, 2),
                    "baseline_profit_margin": round(margin0, 2),
                    "baseline_customer_retention": round(ret0, 2),
                    "baseline_cac": round(cac0, 2),
                    "baseline_efficiency": round(eff0, 2),
                    "baseline_risk": round(risk0, 2),
                    "price_change_pct": round(price_chg, 2),
                    "marketing_spend_change_pct": 0.0,
                    "supplier_cost_change_pct": 0.0,
                    "demand_change_pct": round(dem_chg, 2),
                    "target_revenue_change_pct": round(_clip(((rev1 / max(rev0, 1.0)) - 1.0) * 100.0, -55.0, 85.0), 2),
                    "target_margin_delta_pts": round(_clip(margin1 - margin0, -20.0, 20.0), 2),
                    "target_retention_delta_pts": round(_clip(ret1 - ret0, -25.0, 25.0), 2),
                    "target_cac_change_pct": round(_clip(((cac1 / cac0) - 1.0) * 100.0, -45.0, 65.0), 2),
                    "target_efficiency_delta_pts": round(_clip(eff1 - eff0, -20.0, 20.0), 2),
                    "target_risk_delta_pts": round(_clip(risk1 - risk0, -30.0, 30.0), 2),
                    "sample_weight": 1.0,
                })

    return pd.DataFrame(records, columns=UNIFIED_COLUMNS)


def process_advertising(csv_path: Path) -> pd.DataFrame:
    if not csv_path.exists():
        return pd.DataFrame(columns=UNIFIED_COLUMNS)

    df = pd.read_csv(csv_path)
    cols_lower = {c.lower(): c for c in df.columns}
    if not {"tv", "radio", "newspaper", "sales"}.issubset(cols_lower.keys()):
        return pd.DataFrame(columns=UNIFIED_COLUMNS)

    df["spend"] = (
        df[cols_lower["tv"]] + df[cols_lower["radio"]] + df[cols_lower["newspaper"]]
    ).clip(lower=1.0)
    df["sales_val"] = df[cols_lower["sales"]].clip(lower=1.0)
    df = df.sort_values("spend").reset_index(drop=True)

    records: List[Dict[str, Any]] = []
    # Pair campaign observations across budget transitions
    for step in [1, 3, 5]:
        for i in range(0, len(df) - step, 2):
            r0 = df.iloc[i]
            r1 = df.iloc[i + step]
            mkt_chg = _clip(((r1["spend"] / r0["spend"]) - 1.0) * 100.0, -60.0, 120.0)
            rev_chg = _clip(((r1["sales_val"] / r0["sales_val"]) - 1.0) * 100.0, -50.0, 85.0)
            roi0 = float(r0["sales_val"]) / float(r0["spend"])
            roi1 = float(r1["sales_val"]) / float(r1["spend"])
            margin0 = _clip(12.0 + roi0 * 95.0, 8.0, 45.0)
            margin1 = _clip(12.0 + roi1 * 95.0, 8.0, 45.0)
            cac0 = _clip(float(r0["spend"]) / float(r0["sales_val"]) * 55.0, 120.0, 2200.0)
            cac1 = _clip(float(r1["spend"]) / float(r1["sales_val"]) * 55.0, 120.0, 2200.0)
            eff0 = _clip(60.0 + roi0 * 180.0, 40.0, 95.0)
            eff1 = _clip(60.0 + roi1 * 180.0, 40.0, 95.0)

            records.append({
                "source_dataset": "advertising_spend",
                "industry": "Consumer & Omnichannel",
                "period_label": f"Campaign #{i}->#{i+step}",
                "baseline_revenue": round(float(r0["sales_val"]) * 85000.0, 2),
                "baseline_profit_margin": round(margin0, 2),
                "baseline_customer_retention": 79.5,
                "baseline_cac": round(cac0, 2),
                "baseline_efficiency": round(eff0, 2),
                "baseline_risk": round(_clip(22.0 + abs(mkt_chg) * 0.12, 10.0, 75.0), 2),
                "price_change_pct": 0.0,
                "marketing_spend_change_pct": round(mkt_chg, 2),
                "supplier_cost_change_pct": 0.0,
                "demand_change_pct": 0.0,
                "target_revenue_change_pct": round(rev_chg, 2),
                "target_margin_delta_pts": round(_clip(margin1 - margin0, -20.0, 20.0), 2),
                "target_retention_delta_pts": round(_clip(mkt_chg * 0.03, -4.0, 6.0), 2),
                "target_cac_change_pct": round(_clip(((cac1 / cac0) - 1.0) * 100.0, -50.0, 80.0), 2),
                "target_efficiency_delta_pts": round(_clip(eff1 - eff0, -20.0, 20.0), 2),
                "target_risk_delta_pts": round(_clip((mkt_chg * 0.08) if mkt_chg > 25 else -1.5, -15.0, 25.0), 2),
                "sample_weight": 0.9,
            })

    return pd.DataFrame(records, columns=UNIFIED_COLUMNS)


def process_sp500_benchmarks(csv_path: Path) -> Dict[str, Any]:
    if not csv_path.exists():
        return {}
    df = pd.read_csv(csv_path)
    if "Sector" not in df.columns:
        return {}
    benchmarks: Dict[str, Any] = {}
    for sector, grp in df.groupby("Sector"):
        mc = pd.to_numeric(grp["Market Cap"], errors="coerce").dropna() if "Market Cap" in grp.columns else pd.Series(dtype=float)
        ebitda = pd.to_numeric(grp["EBITDA"], errors="coerce").dropna() if "EBITDA" in grp.columns else pd.Series(dtype=float)
        ps = pd.to_numeric(grp["Price/Sales"], errors="coerce").dropna() if "Price/Sales" in grp.columns else pd.Series(dtype=float)
        benchmarks[str(sector)] = {
            "company_count": int(len(grp)),
            "median_price_to_sales": round(float(ps.median()), 2) if len(ps) else 2.5,
            "median_ebitda_b": round(float(ebitda.median() / 1e9), 2) if len(ebitda) else 1.0,
            "median_market_cap_b": round(float(mc.median() / 1e9), 2) if len(mc) else 20.0,
        }
    return benchmarks


def build_real_world_corpus(force_download: bool = False) -> Dict[str, Any]:
    download_info = download_datasets(force=force_download)

    df_super = process_superstore(RAW_DIR / "superstore.csv")
    df_telco = process_telco_churn(RAW_DIR / "telco_churn.csv")
    df_adv = process_advertising(RAW_DIR / "advertising.csv")
    sp500_benchmarks = process_sp500_benchmarks(RAW_DIR / "sp500_financials.csv")

    combined = pd.concat([df_super, df_telco, df_adv], ignore_index=True)
    combined = combined.dropna().reset_index(drop=True)

    out_csv = PROCESSED_DIR / "real_world_training_records.csv"
    combined.to_csv(out_csv, index=False)

    registry = {
        "generated_at": datetime.now(timezone.utc).isoformat(),
        "total_training_records": int(len(combined)),
        "processed_csv": str(out_csv),
        "sources": {
            "superstore_orders": {
                **REAL_DATASET_SOURCES["superstore_orders"],
                "raw_status": download_info.get("superstore_orders", {}),
                "extracted_records": int(len(df_super)),
            },
            "telco_churn": {
                **REAL_DATASET_SOURCES["telco_churn"],
                "raw_status": download_info.get("telco_churn", {}),
                "extracted_records": int(len(df_telco)),
            },
            "advertising_spend": {
                **REAL_DATASET_SOURCES["advertising_spend"],
                "raw_status": download_info.get("advertising_spend", {}),
                "extracted_records": int(len(df_adv)),
            },
            "sp500_financials": {
                **REAL_DATASET_SOURCES["sp500_financials"],
                "raw_status": download_info.get("sp500_financials", {}),
                "sectors_indexed": len(sp500_benchmarks),
            },
        },
        "sp500_sector_benchmarks": sp500_benchmarks,
    }

    reg_path = PROCESSED_DIR / "dataset_registry.json"
    reg_path.write_text(json.dumps(registry, indent=2), encoding="utf-8")
    return registry


if __name__ == "__main__":
    info = build_real_world_corpus(force_download=False)
    print(json.dumps({
        "total_training_records": info["total_training_records"],
        "sources": {k: v.get("extracted_records", v.get("sectors_indexed")) for k, v in info["sources"].items()},
    }, indent=2))
