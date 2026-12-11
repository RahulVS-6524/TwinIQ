"""
TwinIQ Organizational Decision Memory, Similarity-Based Retrieval & Behaviour Pattern Miner.

Combines standardized weighted k-NN similarity over organizational decision history
and cross-industry real-world training records to retrieve relevant precedents,
detect recurring organizational behaviour patterns, and synthesize actionable lessons.
"""

from __future__ import annotations

from pathlib import Path
from typing import Any, Dict, List

import numpy as np
import pandas as pd
from sklearn.neighbors import NearestNeighbors
from sklearn.preprocessing import StandardScaler

from data.fetch_real_datasets import PROCESSED_DIR


def _safe_float(val: Any, default: float = 0.0) -> float:
    try:
        if val is None:
            return default
        f = float(val)
        return f if np.isfinite(f) else default
    except (TypeError, ValueError):
        return default


def _build_feature_vector(rec: Dict[str, Any]) -> np.ndarray:
    """
    Constructs a 10-D feature vector pairing 4 strategic lever dimensions
    (weighted higher for action-similarity) with 6 business-state dimensions.
    """
    rev = max(_safe_float(rec.get("baseline_revenue"), 1000000.0), 1.0)
    return np.array([
        _safe_float(rec.get("price_change_pct"), 0.0) * 2.4,
        _safe_float(rec.get("marketing_spend_change_pct"), 0.0) * 2.0,
        _safe_float(rec.get("supplier_cost_change_pct"), 0.0) * 2.0,
        _safe_float(rec.get("demand_change_pct"), 0.0) * 2.0,
        np.log1p(rev),
        _safe_float(rec.get("baseline_profit_margin"), 15.0),
        _safe_float(rec.get("baseline_customer_retention"), 80.0),
        _safe_float(rec.get("baseline_cac"), 600.0) / 100.0,
        _safe_float(rec.get("baseline_efficiency"), 75.0),
        _safe_float(rec.get("baseline_risk"), 28.0),
    ], dtype=float)


def mine_behaviour_patterns(history: List[Dict[str, Any]]) -> List[Dict[str, Any]]:
    """Extracts recurring organizational behaviour patterns from historical strategy records."""
    if not history:
        return []

    patterns: List[Dict[str, Any]] = []

    def summarize(code: str, title: str, subset: List[Dict[str, Any]], interpretation: str) -> None:
        if not subset:
            return
        n = len(subset)
        succ = sum(1 for r in subset if str(r.get("outcome_status", "")).upper() == "SUCCESS")
        avg_rev = float(np.mean([_safe_float(r.get("revenue_delta_percent")) for r in subset]))
        avg_mar = float(np.mean([_safe_float(r.get("margin_delta_pts")) for r in subset]))
        avg_ret = float(np.mean([_safe_float(r.get("retention_delta_pts")) for r in subset]))
        patterns.append({
            "pattern_code": code,
            "title": title,
            "occurrences": n,
            "success_rate_percent": round((succ / n) * 100.0, 1),
            "avg_revenue_delta_percent": round(avg_rev, 2),
            "avg_margin_delta_pts": round(avg_mar, 2),
            "avg_retention_delta_pts": round(avg_ret, 2),
            "interpretation": interpretation,
        })

    # 1. Significant price hikes (>= 10%)
    high_price = [r for r in history if _safe_float(r.get("price_change_pct")) >= 10.0]
    if high_price:
        avg_ret = float(np.mean([_safe_float(r.get("retention_delta_pts")) for r in high_price]))
        interp = (
            f"Aggressive price increases (>= +10%) historically shifted customer retention by {avg_ret:+.2f} pts."
            + (" Customers exhibit high price elasticity; prefer smaller or segmented tiers." if avg_ret < -0.5 else "")
        )
        summarize("HIGH_PRICE_ELASTICITY", "Pricing Sensitivity & Retention Response", high_price, interp)

    # 2. Moderate / Segmented price increases (1% - 9.9%)
    mod_price = [r for r in history if 0.5 <= _safe_float(r.get("price_change_pct")) < 10.0]
    if mod_price:
        summarize(
            "SEGMENTED_PRICING_GAIN",
            "Controlled Pricing Margin Expansion",
            mod_price,
            "Measured price adjustments (< +10%) preserve customer loyalty while lifting operating margin.",
        )

    # 3. Aggressive marketing expansion (>= 30%)
    high_mkt = [r for r in history if _safe_float(r.get("marketing_spend_change_pct")) >= 30.0]
    if high_mkt:
        avg_mar = float(np.mean([_safe_float(r.get("margin_delta_pts")) for r in high_mkt]))
        summarize(
            "AGGRESSIVE_MARKETING_DIMINISHING_RETURNS",
            "Marketing Scaling & Margin Trade-Off",
            high_mkt,
            f"Rapid marketing budget increases (>= +30%) produced an average margin shift of {avg_mar:+.2f} pts due to CAC saturation.",
        )

    # 4. Moderate marketing investment (5% - 29.9%)
    mod_mkt = [r for r in history if 0.5 <= _safe_float(r.get("marketing_spend_change_pct")) < 30.0]
    if mod_mkt:
        summarize(
            "BALANCED_ACQUISITION_GROWTH",
            "Disciplined Customer Acquisition Growth",
            mod_mkt,
            "Phased marketing investments (+5% to +29%) expand revenue without destabilizing CAC or EBITDA margin.",
        )

    # 5. Supplier cost shocks (>= 5%)
    sup_shock = [r for r in history if _safe_float(r.get("supplier_cost_change_pct")) >= 5.0]
    if sup_shock:
        summarize(
            "SUPPLIER_COST_COMPRESSION",
            "Supply Chain Cost Margin Compression",
            sup_shock,
            "Supplier cost inflation directly erodes unit margins unless hedged or offset by efficiency gains.",
        )

    # 6. Demand volatility
    dem_events = [r for r in history if abs(_safe_float(r.get("demand_change_pct"))) >= 5.0]
    if dem_events:
        summarize(
            "DEMAND_OPERATING_LEVERAGE",
            "Operating Leverage Under Demand Shifts",
            dem_events,
            "Demand shifts amplify fixed-cost absorption and operational capacity strain.",
        )

    return patterns


def _retrieve_real_world_analogues(query: Dict[str, Any], top_k: int = 3) -> List[Dict[str, Any]]:
    corpus_csv: Path = PROCESSED_DIR / "real_world_training_records.csv"
    if not corpus_csv.exists():
        return []
    df = pd.read_csv(corpus_csv)
    if df.empty:
        return []

    cols = [
        "price_change_pct",
        "marketing_spend_change_pct",
        "supplier_cost_change_pct",
        "demand_change_pct",
        "baseline_profit_margin",
        "baseline_customer_retention",
    ]
    mat = df[cols].fillna(0.0).to_numpy(dtype=float)
    weights = np.array([2.5, 2.0, 2.0, 2.0, 0.8, 0.8])
    scaler = StandardScaler()
    mat_scaled = scaler.fit_transform(mat) * weights

    q_vec = np.array([[
        _safe_float(query.get("price_change_pct")),
        _safe_float(query.get("marketing_spend_change_pct")),
        _safe_float(query.get("supplier_cost_change_pct")),
        _safe_float(query.get("demand_change_pct")),
        _safe_float(query.get("baseline_profit_margin"), 15.0),
        _safe_float(query.get("baseline_customer_retention"), 80.0),
    ]], dtype=float)
    q_scaled = scaler.transform(q_vec) * weights

    nn = NearestNeighbors(n_neighbors=min(top_k, len(df)), metric="euclidean")
    nn.fit(mat_scaled)
    dists, indices = nn.kneighbors(q_scaled)

    analogues = []
    for dist, idx in zip(dists[0], indices[0]):
        row = df.iloc[int(idx)]
        sim_score = float(np.clip(100.0 * np.exp(-0.28 * float(dist)), 35.0, 99.5))
        analogues.append({
            "source_dataset": str(row.get("source_dataset", "")),
            "industry": str(row.get("industry", "")),
            "period_label": str(row.get("period_label", "")),
            "similarity_score": round(sim_score, 1),
            "price_change_pct": round(_safe_float(row.get("price_change_pct")), 2),
            "marketing_spend_change_pct": round(_safe_float(row.get("marketing_spend_change_pct")), 2),
            "supplier_cost_change_pct": round(_safe_float(row.get("supplier_cost_change_pct")), 2),
            "demand_change_pct": round(_safe_float(row.get("demand_change_pct")), 2),
            "observed_revenue_delta_pct": round(_safe_float(row.get("target_revenue_change_pct")), 2),
            "observed_margin_delta_pts": round(_safe_float(row.get("target_margin_delta_pts")), 2),
            "observed_retention_delta_pts": round(_safe_float(row.get("target_retention_delta_pts")), 2),
        })
    return analogues


def analyze_decision_memory(payload: Dict[str, Any]) -> Dict[str, Any]:
    history: List[Dict[str, Any]] = payload.get("history_records") or []
    top_k = int(payload.get("top_k") or 4)
    q_type = str(payload.get("scenario_type") or "MULTI_LEVER").upper()
    q_price = _safe_float(payload.get("price_change_pct"))
    q_mkt = _safe_float(payload.get("marketing_spend_change_pct"))
    q_sup = _safe_float(payload.get("supplier_cost_change_pct"))
    q_dem = _safe_float(payload.get("demand_change_pct"))

    patterns = mine_behaviour_patterns(history)
    analogues = _retrieve_real_world_analogues(payload, top_k=3)

    if not history:
        return {
            "advisory_severity": "INFO",
            "advisory_headline": "No Prior Organizational Precedents Logged",
            "advisory_message": "TwinIQ has no historical decision memory yet for this business. Cross-industry real-world analogues have been retrieved to guide baseline expectations.",
            "suggested_alternative": "Execute and evaluate outcomes to build your organization's historical decision memory.",
            "similar_precedents": [],
            "behaviour_patterns": patterns,
            "real_world_analogues": analogues,
        }

    # Domain-calibrated feature scaling so small history sets don't over-amplify tiny baseline differences
    scales = np.array([10.0, 25.0, 10.0, 15.0, 1.5, 10.0, 10.0, 4.0, 15.0, 15.0], dtype=float)
    dim_weights = np.array([2.6, 2.2, 2.2, 2.2, 0.5, 0.7, 0.8, 0.5, 0.5, 0.6], dtype=float)

    q_vec = (_build_feature_vector(payload) / scales) * dim_weights

    scored: List[Dict[str, Any]] = []
    for rec in history:
        h_vec = (_build_feature_vector(rec) / scales) * dim_weights
        dist = float(np.linalg.norm(h_vec - q_vec))
        base_sim = 100.0 * np.exp(-0.22 * dist)
        rec_type = str(rec.get("scenario_type") or "").upper()
        if rec_type == q_type and q_type != "MULTI_LEVER":
            base_sim = min(99.5, base_sim + 12.0)
        elif rec_type != q_type and q_type != "MULTI_LEVER":
            base_sim *= 0.75
        sim_score = round(float(np.clip(base_sim, 15.0, 99.5)), 1)
        scored.append({**rec, "similarity_score": sim_score})

    scored.sort(key=lambda r: r["similarity_score"], reverse=True)
    top_matches = scored[:top_k]

    # Synthesize contextual lesson-learned advisory from top similar organizational records
    relevant = [m for m in top_matches if m["similarity_score"] >= 50.0] or top_matches[:2]
    unsuccessful = [m for m in relevant if str(m.get("outcome_status", "")).upper() in ("UNSUCCESSFUL", "FAILURE")]
    successful = [m for m in relevant if str(m.get("outcome_status", "")).upper() == "SUCCESS"]

    avg_ret_delta = float(np.mean([_safe_float(m.get("retention_delta_pts")) for m in relevant]))
    avg_mar_delta = float(np.mean([_safe_float(m.get("margin_delta_pts")) for m in relevant]))
    avg_rev_delta = float(np.mean([_safe_float(m.get("revenue_delta_percent")) for m in relevant]))

    if q_price >= 10.0 and (avg_ret_delta < -1.0 or any(_safe_float(m.get("retention_delta_pts")) < -1.5 and _safe_float(m.get("price_change_pct")) >= 10.0 for m in relevant)):
        severity = "WARNING"
        headline = "Historical Price-Increase Retention Risk Detected"
        message = (
            "Your organization previously experienced declining customer retention following a significant price increase. "
            f"Across {len(relevant)} similar historical decisions, average retention shifted by {avg_ret_delta:+.2f} pts. "
            "Consider a smaller increase or a segmented pricing strategy."
        )
        alternative = "Test a phased +5% to +8% adjustment or restrict price increases to low-churn enterprise tiers."
    elif unsuccessful and len(unsuccessful) >= len(successful):
        severity = "WARNING"
        top_fail = unsuccessful[0]
        headline = f"Caution: Similar Strategy Previously Underperformed ({top_fail.get('similarity_score')}% Match)"
        message = (
            f"In '{top_fail.get('strategy_title')}', a similar decision yielded { _safe_float(top_fail.get('revenue_delta_percent')):+.2f}% revenue "
            f"and {_safe_float(top_fail.get('margin_delta_pts')):+.2f} pts margin. Lesson learned: {top_fail.get('lesson_learned')}"
        )
        alternative = top_fail.get("recommended_adjustment") or "Reduce lever magnitude or run a controlled pilot first."
    elif q_mkt >= 30.0 and avg_mar_delta < -1.0:
        severity = "CAUTION"
        headline = "Historical Marketing Margin Compression Pattern"
        message = (
            f"Previous aggressive marketing increases yielded {avg_rev_delta:+.2f}% revenue but compressed operating margin by {avg_mar_delta:+.2f} pts due to rising CAC."
        )
        alternative = "Cap marketing expansion at +15% to +25% and optimize high-converting channels first."
    elif successful:
        severity = "POSITIVE"
        top_win = successful[0]
        headline = f"Favorable Organizational Precedent ({top_win.get('similarity_score')}% Match)"
        message = (
            f"Your organization achieved positive outcomes in '{top_win.get('strategy_title')}' "
            f"(Revenue {_safe_float(top_win.get('revenue_delta_percent')):+.2f}%, Margin {_safe_float(top_win.get('margin_delta_pts')):+.2f} pts, "
            f"Retention {_safe_float(top_win.get('retention_delta_pts')):+.2f} pts). Key takeaway: {top_win.get('lesson_learned')}"
        )
        alternative = top_win.get("recommended_adjustment") or "Proceed with execution while tracking post-launch retention KPIs."
    else:
        severity = "INFO"
        headline = "Balanced Historical Precedent Retrieved"
        message = (
            f"Retrieved {len(relevant)} comparable organizational decisions (avg revenue {avg_rev_delta:+.2f}%, avg margin {avg_mar_delta:+.2f} pts)."
        )
        alternative = "Monitor leading retention and CAC indicators closely during rollout."

    return {
        "advisory_severity": severity,
        "advisory_headline": headline,
        "advisory_message": message,
        "suggested_alternative": alternative,
        "similar_precedents": top_matches,
        "behaviour_patterns": patterns,
        "real_world_analogues": analogues,
    }
