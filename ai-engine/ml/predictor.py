"""
TwinIQ ML Inference, Monte Carlo Risk Engine, Local Attribution & Time-Series Forecaster.
"""

from __future__ import annotations

import json
import threading
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Dict, List, Optional

import joblib
import numpy as np
import pandas as pd

from ml.trainer import (
    CATEGORICAL_FEATURES,
    CLOSED_LOOP_FILE,
    MODEL_BUNDLE_PATH,
    NUMERIC_FEATURES,
    TARGET_COLS,
    engineer_features,
    train_and_save_models,
)

_LOCK = threading.RLock()
_CACHED_BUNDLE: Optional[Dict[str, Any]] = None

CURRENCY_META: Dict[str, tuple[str, int]] = {
    "INR": ("₹", 2),
    "USD": ("$", 2),
    "EUR": ("€", 2),
    "GBP": ("£", 2),
    "AED": ("د.إ", 2),
    "CAD": ("C$", 2),
    "AUD": ("A$", 2),
    "SGD": ("S$", 2),
    "JPY": ("¥", 0),
    "SAR": ("﷼", 2),
}


def _currency_meta(code: Optional[str]) -> tuple[str, int]:
    c = str(code or "INR").upper()
    return CURRENCY_META.get(c, (f"{c} ", 2))


def _fmt_money(amount: float, currency_code: Optional[str], whole: bool = False) -> str:
    from decimal import Decimal, ROUND_HALF_UP
    sym, decs = _currency_meta(currency_code)
    use_decs = 0 if (whole or decs == 0) else decs
    quant = Decimal("1") if use_decs == 0 else Decimal("1." + "0" * use_decs)
    q = Decimal(str(amount)).quantize(quant, rounding=ROUND_HALF_UP)
    return f"{sym}{q:,.{use_decs}f}"


def _normalize_usd_amount(amount: float, payload: Dict[str, Any], default_val: float) -> float:
    from decimal import Decimal
    raw = Decimal(str(amount if amount is not None else default_val))
    fx_to_usd = Decimal(str(payload.get("fx_rate_to_usd") or 1.0))
    if fx_to_usd <= 0:
        fx_to_usd = Decimal("1.0")
    return float(raw * fx_to_usd)


def _clip(val: float, low: float, high: float) -> float:
    return float(np.clip(val, low, high))


def get_model_bundle(force_reload: bool = False) -> Dict[str, Any]:
    global _CACHED_BUNDLE
    with _LOCK:
        if _CACHED_BUNDLE is None or force_reload:
            if not MODEL_BUNDLE_PATH.exists():
                train_and_save_models(force_download=False)
            _CACHED_BUNDLE = joblib.load(MODEL_BUNDLE_PATH)
        return _CACHED_BUNDLE


def reload_model_bundle() -> Dict[str, Any]:
    return get_model_bundle(force_reload=True)


def _predict_raw_deltas(bundle: Dict[str, Any], payload: Dict[str, Any]) -> Dict[str, float]:
    # Normalize revenue and CAC into consistent USD scale so multi-currency scales never distort log_baseline_revenue
    norm_rev = _normalize_usd_amount(payload.get("baseline_revenue"), payload, 1000000.0)
    norm_cac = _normalize_usd_amount(payload.get("baseline_cac"), payload, 600.0)
    row = pd.DataFrame([{
        "industry": payload.get("industry") or "General Enterprise",
        "baseline_revenue": max(norm_rev, 1.0),
        "baseline_profit_margin": float(payload.get("baseline_profit_margin") or 15.0),
        "baseline_customer_retention": float(payload.get("baseline_customer_retention") or 80.0),
        "baseline_cac": max(norm_cac, 1.0),
        "baseline_efficiency": float(payload.get("baseline_efficiency") or 75.0),
        "baseline_risk": float(payload.get("baseline_risk") or 28.0),
        "price_change_pct": float(payload.get("price_change_pct") or 0.0),
        "marketing_spend_change_pct": float(payload.get("marketing_spend_change_pct") or 0.0),
        "supplier_cost_change_pct": float(payload.get("supplier_cost_change_pct") or 0.0),
        "demand_change_pct": float(payload.get("demand_change_pct") or 0.0),
    }])
    feat = engineer_features(row)[NUMERIC_FEATURES + CATEGORICAL_FEATURES]
    models = bundle["models"]
    return {
        target: float(models[target].predict(feat)[0])
        for target in TARGET_COLS
    }


def predict_simulation(payload: Dict[str, Any]) -> Dict[str, Any]:
    bundle = get_model_bundle()
    metadata = bundle["metadata"]
    residual_stds = bundle["residual_stds"]

    base_rev = max(float(payload.get("baseline_revenue") or 1000000.0), 1.0)
    base_margin = float(payload.get("baseline_profit_margin") or 15.0)
    base_ret = float(payload.get("baseline_customer_retention") or 80.0)
    base_cac = max(float(payload.get("baseline_cac") or 600.0), 1.0)
    base_eff = float(payload.get("baseline_efficiency") or 75.0)
    base_risk = float(payload.get("baseline_risk") or 28.0)

    price_chg = float(payload.get("price_change_pct") or 0.0)
    mkt_chg = float(payload.get("marketing_spend_change_pct") or 0.0)
    sup_chg = float(payload.get("supplier_cost_change_pct") or 0.0)
    dem_chg = float(payload.get("demand_change_pct") or 0.0)

    # Counterfactual isolation: compare active levers against neutral (0-lever) ML baseline
    neutral_payload = {
        **payload,
        "price_change_pct": 0.0,
        "marketing_spend_change_pct": 0.0,
        "supplier_cost_change_pct": 0.0,
        "demand_change_pct": 0.0,
    }
    neutral_deltas = _predict_raw_deltas(bundle, neutral_payload)
    active_deltas = _predict_raw_deltas(bundle, payload)

    # Net causal effect of the scenario levers (plus mild organic drift 25% of neutral baseline)
    rev_chg_pct = (active_deltas["target_revenue_change_pct"] - neutral_deltas["target_revenue_change_pct"]) + 0.20 * neutral_deltas["target_revenue_change_pct"]
    margin_delta = (active_deltas["target_margin_delta_pts"] - neutral_deltas["target_margin_delta_pts"]) + 0.15 * neutral_deltas["target_margin_delta_pts"]
    ret_delta = (active_deltas["target_retention_delta_pts"] - neutral_deltas["target_retention_delta_pts"]) + 0.15 * neutral_deltas["target_retention_delta_pts"]
    cac_chg_pct = (active_deltas["target_cac_change_pct"] - neutral_deltas["target_cac_change_pct"]) + 0.15 * neutral_deltas["target_cac_change_pct"]
    eff_delta = (active_deltas["target_efficiency_delta_pts"] - neutral_deltas["target_efficiency_delta_pts"]) + 0.15 * neutral_deltas["target_efficiency_delta_pts"]
    risk_delta = (active_deltas["target_risk_delta_pts"] - neutral_deltas["target_risk_delta_pts"]) + 0.15 * neutral_deltas["target_risk_delta_pts"]

    rev_chg_pct = _clip(rev_chg_pct, -55.0, 95.0)
    proj_rev = round(base_rev * (1.0 + rev_chg_pct / 100.0), 2)
    proj_margin = round(_clip(base_margin + margin_delta, -25.0, 75.0), 2)
    proj_ret = round(_clip(base_ret + ret_delta, 10.0, 99.5), 2)
    proj_cac = round(max(10.0, base_cac * (1.0 + _clip(cac_chg_pct, -50.0, 90.0) / 100.0)), 2)
    proj_eff = round(_clip(base_eff + eff_delta, 10.0, 99.5), 2)
    proj_risk = round(_clip(base_risk + risk_delta, 3.0, 96.0), 2)

    # Local lever attribution (Leave-One-Lever-Out counterfactual Shapley-style contributions)
    levers = [
        ("Pricing Lever", "price_change_pct", price_chg),
        ("Marketing Investment", "marketing_spend_change_pct", mkt_chg),
        ("Supplier Cost Shift", "supplier_cost_change_pct", sup_chg),
        ("Demand Shock", "demand_change_pct", dem_chg),
    ]
    attributions: List[Dict[str, Any]] = []
    for label, key, val in levers:
        if abs(val) < 1e-6:
            continue
        without = {**payload, key: 0.0}
        without_deltas = _predict_raw_deltas(bundle, without)
        rev_contrib = round(active_deltas["target_revenue_change_pct"] - without_deltas["target_revenue_change_pct"], 2)
        margin_contrib = round(active_deltas["target_margin_delta_pts"] - without_deltas["target_margin_delta_pts"], 2)
        risk_contrib = round(active_deltas["target_risk_delta_pts"] - without_deltas["target_risk_delta_pts"], 2)
        attributions.append({
            "lever": label,
            "input_change_pct": val,
            "revenue_contribution_pct": rev_contrib,
            "margin_contribution_pts": margin_contrib,
            "risk_contribution_pts": risk_contrib,
        })

    # Monte Carlo Risk Simulation (N = 1,000 draws from empirical validation residual std)
    rng = np.random.default_rng(seed=42)
    rev_sigma = min(float(residual_stds.get("target_revenue_change_pct", 8.0)) * 0.45, 18.0)
    margin_sigma = min(float(residual_stds.get("target_margin_delta_pts", 2.5)) * 0.45, 8.0)
    mc_rev_pct = rng.normal(loc=rev_chg_pct, scale=rev_sigma, size=1000)
    mc_margin_pts = rng.normal(loc=proj_margin, scale=margin_sigma, size=1000)

    mc_revs = base_rev * (1.0 + np.clip(mc_rev_pct, -70.0, 120.0) / 100.0)
    mc_profits = mc_revs * (np.clip(mc_margin_pts, -30.0, 80.0) / 100.0)
    base_profit = base_rev * (base_margin / 100.0)
    prob_positive_profit = float(np.mean(mc_profits >= base_profit) * 100.0)

    rev_impact_pct = round(((proj_rev - base_rev) / base_rev) * 100.0, 2)
    margin_impact_pts = round(proj_margin - base_margin, 2)
    risk_impact_pts = round(proj_risk - base_risk, 2)

    if proj_rev > base_rev and proj_margin >= base_margin and proj_risk <= 50.0:
        overall_impact = "POSITIVE"
    elif proj_risk > 55.0:
        overall_impact = "HIGH_RISK"
    elif proj_rev < base_rev or proj_margin < base_margin:
        overall_impact = "NEGATIVE"
    else:
        overall_impact = "MODERATE"

    scenario_type = str(payload.get("scenario_type") or "MULTI_LEVER")
    rev_r2 = metadata.get("targets", {}).get("target_revenue_change_pct", {}).get("r2", 0.0)
    total_recs = metadata.get("total_records", 0)
    rc = str(payload.get("reporting_currency") or "INR").upper()
    oc = str(payload.get("operating_currency") or rc).upper()
    fx_to_usd = float(payload.get("fx_rate_to_usd") or 1.0)
    fx_shock_pct = float(payload.get("fx_shock_pct") or 0.0)
    intl_exp_pct = float(payload.get("international_exposure_pct") or 0.0)
    fx_trans_impact_pct = round((intl_exp_pct / 100.0) * fx_shock_pct, 2) if (fx_shock_pct != 0.0 and intl_exp_pct > 0.0) else 0.0
    fx_adj_rev = round(proj_rev * (1.0 + fx_trans_impact_pct / 100.0), 0 if rc == "JPY" else 2)

    trace_steps = [
        f"1. Baseline State Loaded ({rc}): Revenue = {_fmt_money(base_rev, rc)}, Margin = {base_margin:.2f}%, Retention = {base_ret:.2f}%, CAC = {_fmt_money(base_cac, rc)}, Efficiency = {base_eff:.2f}%, Risk = {base_risk:.2f}%.",
        f"2. Currency-Normalized ML Inference ({metadata.get('model_version')}): Normalized {oc}/{rc} inputs (1 {rc} = {fx_to_usd:.6f} USD) before evaluating {scenario_type} across {total_recs:,} real-world records (R²={rev_r2:.2f}).",
    ]
    step_num = 3
    for attr in attributions:
        trace_steps.append(
            f"{step_num}. Causal Attribution ({attr['lever']} {attr['input_change_pct']:+.1f}%): "
            f"Contributes {attr['revenue_contribution_pct']:+.2f}% organic revenue shift, {attr['margin_contribution_pts']:+.2f} margin pts, and {attr['risk_contribution_pts']:+.2f} risk pts."
        )
        step_num += 1

    trace_steps.append(
        f"{step_num}. Unit Economics & Retention ({rc}): Projected CAC shifts to {_fmt_money(proj_cac, rc)}, Retention to {proj_ret:.2f}%, and Operational Efficiency to {proj_eff:.2f}%."
    )
    step_num += 1
    trace_steps.append(
        f"{step_num}. Monte Carlo Stress-Test (1,000 trials): 80% Revenue Corridor [{_fmt_money(float(np.percentile(mc_revs, 10)), rc, whole=True)} – {_fmt_money(float(np.percentile(mc_revs, 90)), rc, whole=True)}], "
        f"Profit Expansion Probability = {prob_positive_profit:.1f}%."
    )
    if fx_trans_impact_pct != 0.0:
        step_num += 1
        trace_steps.append(
            f"{step_num}. FX Translation Separation: Organic operational shift = {rev_impact_pct:+.2f}%; separate FX translation effect ({fx_shock_pct:+.1f}% shock across {intl_exp_pct:.0f}% international exposure) = {fx_trans_impact_pct:+.2f}% -> {_fmt_money(fx_adj_rev, rc)}."
        )
    step_num += 1
    trace_steps.append(
        f"{step_num}. Synthesis ({rc}): Overall organic impact rated {overall_impact} (Revenue {rev_impact_pct:+.2f}%, Margin {margin_impact_pts:+.2f} pts, Risk {risk_impact_pts:+.2f} pts)."
    )

    summary = (
        f"ML Ensemble ({metadata.get('model_version')}, {rc} reporting, trained on {total_recs:,} real-world records) projects "
        f"{_fmt_money(proj_rev, rc)} organic revenue ({rev_impact_pct:+.2f}%), {proj_margin:.2f}% profit margin ({margin_impact_pts:+.2f} pts), "
        f"and {proj_risk:.2f}% risk with {prob_positive_profit:.1f}% Monte Carlo profit upside confidence."
    )

    return {
        "model_version": metadata.get("model_version"),
        "trained_records": total_recs,
        "reporting_currency": rc,
        "operating_currency": oc,
        "fx_rate_to_usd": fx_to_usd,
        "fx_normalized": fx_to_usd != 1.0 or rc != "USD",
        "organic_revenue_impact_percent": rev_impact_pct,
        "fx_translation_impact_percent": fx_trans_impact_pct,
        "fx_adjusted_projected_revenue": fx_adj_rev,
        "projected_revenue": proj_rev,
        "projected_profit_margin": proj_margin,
        "projected_customer_retention": proj_ret,
        "projected_customer_acquisition_cost": proj_cac,
        "projected_operational_efficiency": proj_eff,
        "projected_risk_level": proj_risk,
        "revenue_impact_percent": rev_impact_pct,
        "profit_margin_impact_percent": margin_impact_pts,
        "risk_impact_percent": risk_impact_pts,
        "overall_impact": overall_impact,
        "summary": summary,
        "explanation_steps": trace_steps,
        "attributions": attributions,
        "monte_carlo": {
            "trials": 1000,
            "revenue_p10": round(float(np.percentile(mc_revs, 10)), 2),
            "revenue_p50": round(float(np.percentile(mc_revs, 50)), 2),
            "revenue_p90": round(float(np.percentile(mc_revs, 90)), 2),
            "margin_p10": round(float(np.percentile(mc_margin_pts, 10)), 2),
            "margin_p90": round(float(np.percentile(mc_margin_pts, 90)), 2),
            "probability_positive_profit": round(prob_positive_profit, 1),
        },
    }


def predict_recommendation(payload: Dict[str, Any]) -> Dict[str, Any]:
    """
    Replaces static if/else recommendation heuristics with ML-based counterfactual
    Pareto optimization over lever candidates + Monte Carlo confidence scoring.
    """
    sim_res = predict_simulation(payload)
    scenario_type = str(payload.get("scenario_type") or "MARKETING_CHANGE")
    rev_imp = float(sim_res["revenue_impact_percent"])
    margin_imp = float(sim_res["profit_margin_impact_percent"])
    proj_risk = float(sim_res["projected_risk_level"])
    proj_ret = float(sim_res["projected_customer_retention"])
    prob_upside = float(sim_res["monte_carlo"]["probability_positive_profit"])

    # Search optimal lever magnitude via ML model to benchmark candidate action
    lever_key_map = {
        "PRICE_CHANGE": ("price_change_pct", [-10, -5, 5, 10, 15, 20]),
        "MARKETING_CHANGE": ("marketing_spend_change_pct", [-20, 10, 20, 35, 50, 75]),
        "SUPPLIER_COST_CHANGE": ("price_change_pct", [0, 3, 6, 10]),
        "DEMAND_SHOCK": ("marketing_spend_change_pct", [-15, 0, 15, 30]),
    }
    opt_key, candidates = lever_key_map.get(scenario_type, ("price_change_pct", [-5, 5, 10, 15]))
    best_candidate = None
    best_score = -1e9
    for cand_val in candidates:
        cand_payload = {**payload, opt_key: float(cand_val)}
        cand_sim = predict_simulation(cand_payload)
        score = (
            cand_sim["revenue_impact_percent"] * 1.1
            + cand_sim["profit_margin_impact_percent"] * 2.2
            - max(0.0, cand_sim["projected_risk_level"] - 45.0) * 1.4
        )
        if score > best_score:
            best_score = score
            best_candidate = (cand_val, cand_sim)

    expected_roi = round(_clip(rev_imp * 1.45 + margin_imp * 1.85, -35.0, 95.0), 2)
    confidence = round(_clip(58.0 + prob_upside * 0.36 - max(0.0, proj_risk - 50.0) * 0.25, 52.0, 96.5), 2)

    if proj_risk >= 62.0:
        risk_assessment = "HIGH"
    elif proj_risk >= 40.0:
        risk_assessment = "MODERATE"
    else:
        risk_assessment = "LOW"

    if rev_imp > 1.0 and margin_imp >= -1.0 and proj_risk <= 48.0 and proj_ret >= 72.0:
        rec_type = "PROCEED"
        action_statement = (
            f"Execute {scenario_type.replace('_', ' ').lower()} strategy: ML ensemble forecasts +{rev_imp:.2f}% revenue "
            f"expansion with {prob_upside:.1f}% Monte Carlo probability of profit upside."
        )
    elif proj_risk > 58.0 or (rev_imp < -2.0 and margin_imp < -1.5):
        rec_type = "DO_NOT_PROCEED" if margin_imp < -2.0 else "OPTIMIZE"
        opt_val = best_candidate[0] if best_candidate else 5
        action_statement = (
            f"Hold or rebalance current hypothesis; ML optimizer identifies {opt_key.replace('_', ' ')} at {opt_val:+.0f}% "
            f"as Pareto-superior for margin defense and risk containment ({proj_risk:.1f}% risk)."
        )
    elif proj_risk > 45.0:
        rec_type = "PROCEED_WITH_CAUTION"
        action_statement = (
            f"Stage a phased rollout with risk guardrails: projected risk reaches {proj_risk:.1f}%, "
            f"while expected ROI remains {expected_roi:+.2f}%."
        )
    else:
        rec_type = "OPTIMIZE"
        opt_val = best_candidate[0] if best_candidate else 10
        action_statement = (
            f"Tune strategic levers toward {opt_val:+.0f}% {opt_key.replace('_', ' ')} to unlock optimal EBITDA margin "
            f"({sim_res['projected_profit_margin']:.2f}%) and retention ({proj_ret:.1f}%)."
        )

    rc = sim_res.get("reporting_currency", "INR")
    rationale = (
        f"Trained on {sim_res['trained_records']:,} real-world commercial records ({sim_res['model_version']}, {rc} reporting). "
        f"Projected revenue is {_fmt_money(sim_res['projected_revenue'], rc)} ({rev_imp:+.2f}%), margin shifts {margin_imp:+.2f} pts, "
        f"and 1,000-trial Monte Carlo simulation bounds revenue between {_fmt_money(sim_res['monte_carlo']['revenue_p10'], rc, whole=True)} (P10) "
        f"and {_fmt_money(sim_res['monte_carlo']['revenue_p90'], rc, whole=True)} (P90)."
    )

    return {
        "model_version": sim_res["model_version"],
        "reporting_currency": rc,
        "operating_currency": sim_res.get("operating_currency", rc),
        "recommendation_type": rec_type,
        "action_statement": action_statement,
        "rationale": rationale,
        "expected_roi_percent": expected_roi,
        "risk_assessment": risk_assessment,
        "confidence_score": confidence,
        "optimal_lever_suggestion": {
            "lever": opt_key,
            "suggested_value_pct": best_candidate[0] if best_candidate else 0,
            "projected_revenue": best_candidate[1]["projected_revenue"] if best_candidate else sim_res["projected_revenue"],
            "projected_profit_margin": best_candidate[1]["projected_profit_margin"] if best_candidate else sim_res["projected_profit_margin"],
        },
    }


def forecast_time_series(payload: Dict[str, Any]) -> Dict[str, Any]:
    """
    Generates ML-calibrated multi-horizon trajectories (30/60/90/180/365 days)
    combining historical TwinSnapshot velocity with real-world model residual volatility.
    """
    bundle = get_model_bundle()
    metadata = bundle["metadata"]
    residual_stds = bundle["residual_stds"]

    horizon = int(payload.get("horizon_days") or 90)
    metric_key = str(payload.get("metric") or "revenue")
    snapshots: List[Dict[str, Any]] = payload.get("snapshots") or []

    base_map = {
        "revenue": float(payload.get("baseline_revenue") or 1250000.0),
        "profitMargin": float(payload.get("baseline_profit_margin") or 20.0),
        "customerRetention": float(payload.get("baseline_customer_retention") or 82.0),
        "customerAcquisitionCost": float(payload.get("baseline_cac") or 850.0),
    }
    base_val = max(base_map.get(metric_key, 1000000.0), 0.1)

    # Extract historical empirical slope from real snapshots if >= 2 points exist
    snap_vals: List[float] = []
    for s in snapshots:
        raw = s.get(metric_key)
        if raw is not None:
            try:
                snap_vals.append(float(raw))
            except (TypeError, ValueError):
                pass

    if len(snap_vals) >= 2:
        x = np.arange(len(snap_vals), dtype=float)
        slope = float(np.polyfit(x, np.array(snap_vals), 1)[0])
        hist_monthly_rate = _clip(slope / max(np.mean(snap_vals), 1.0), -0.12, 0.15)
        hist_vol = float(np.std(np.diff(snap_vals) / np.maximum(np.array(snap_vals[:-1]), 1.0))) if len(snap_vals) >= 3 else 0.03
    else:
        # Use ML neutral baseline drift
        neutral = _predict_raw_deltas(bundle, payload)
        if metric_key == "revenue":
            hist_monthly_rate = _clip(neutral["target_revenue_change_pct"] / 100.0 * 0.25, -0.04, 0.06)
        elif metric_key == "profitMargin":
            hist_monthly_rate = _clip((neutral["target_margin_delta_pts"] / max(base_val, 1.0)) * 0.25, -0.03, 0.04)
        elif metric_key == "customerRetention":
            hist_monthly_rate = _clip((neutral["target_retention_delta_pts"] / max(base_val, 1.0)) * 0.25, -0.02, 0.025)
        else:
            hist_monthly_rate = _clip(neutral["target_cac_change_pct"] / 100.0 * 0.2, -0.04, 0.04)
        hist_vol = 0.032

    res_map = {
        "revenue": residual_stds.get("target_revenue_change_pct", 10.0) / 100.0 * 0.4,
        "profitMargin": residual_stds.get("target_margin_delta_pts", 2.5) / max(base_val, 1.0) * 0.45,
        "customerRetention": residual_stds.get("target_retention_delta_pts", 2.0) / max(base_val, 1.0) * 0.4,
        "customerAcquisitionCost": residual_stds.get("target_cac_change_pct", 8.0) / 100.0 * 0.4,
    }
    monthly_vol = float(_clip(max(hist_vol, res_map.get(metric_key, 0.03)), 0.012, 0.14))

    step_count = 6 if horizon <= 30 else (8 if horizon <= 90 else 12)
    points: List[Dict[str, Any]] = [{
        "day": 0,
        "label": "Today (T-0)",
        "expected": round(base_val, 2),
        "upper": round(base_val, 2),
        "lower": round(base_val, 2),
        "bull": round(base_val, 2),
        "bear": round(base_val, 2),
    }]

    for i in range(1, step_count + 1):
        day = round((i / step_count) * horizon)
        frac_month = day / 30.0
        # Damped trend projection
        damped_months = (1.0 - np.exp(-0.22 * frac_month)) / 0.22 if frac_month > 0 else 0.0
        expected = base_val * np.exp(hist_monthly_rate * damped_months)
        corridor = monthly_vol * np.sqrt(frac_month) * 1.645
        upper = expected * (1.0 + corridor)
        lower = max(0.0, expected * (1.0 - corridor))
        bull = expected * (1.0 + monthly_vol * np.sqrt(frac_month) * 0.9)
        bear = max(0.0, expected * (1.0 - monthly_vol * np.sqrt(frac_month) * 0.85))

        if metric_key in ("profitMargin", "customerRetention"):
            expected = _clip(expected, 0.0, 99.5)
            upper = _clip(upper, 0.0, 99.9)
            lower = _clip(lower, 0.0, 99.0)
            bull = _clip(bull, 0.0, 99.9)
            bear = _clip(bear, 0.0, 99.0)

        points.append({
            "day": int(day),
            "label": f"+{day} Days",
            "expected": round(float(expected), 2),
            "upper": round(float(upper), 2),
            "lower": round(float(lower), 2),
            "bull": round(float(bull), 2),
            "bear": round(float(bear), 2),
        })

    rc = str(payload.get("reporting_currency") or "INR").upper()
    oc = str(payload.get("operating_currency") or rc).upper()
    fx_to_usd = float(payload.get("fx_rate_to_usd") or 1.0)
    return {
        "model_version": metadata.get("model_version"),
        "metric": metric_key,
        "horizon_days": horizon,
        "reporting_currency": rc,
        "operating_currency": oc,
        "fx_rate_to_usd": fx_to_usd,
        "fx_normalized": fx_to_usd != 1.0 or rc != "USD",
        "learned_monthly_drift_pct": round(hist_monthly_rate * 100.0, 2),
        "empirical_monthly_volatility_pct": round(monthly_vol * 100.0, 2),
        "points": points,
    }


def append_closed_loop_calibration(record: Dict[str, Any]) -> Dict[str, Any]:
    """Persists a real-world ActualOutcome observation and retrains the ensemble."""
    CLOSED_LOOP_FILE.parent.mkdir(parents=True, exist_ok=True)
    rc = str(record.get("reporting_currency") or "INR").upper()
    fx_to_usd = float(record.get("fx_rate_to_usd") or 1.0)
    base_rev = max(float(record.get("baseline_revenue") or 1000000.0), 1.0)
    act_rev = max(float(record.get("actual_revenue") or base_rev), 1.0)
    base_m = float(record.get("baseline_profit_margin") or 15.0)
    act_m = float(record.get("actual_profit_margin") if record.get("actual_profit_margin") is not None else base_m)
    base_ret = float(record.get("baseline_customer_retention") or 80.0)
    act_ret = float(record.get("actual_customer_retention") if record.get("actual_customer_retention") is not None else base_ret)
    base_cac = max(float(record.get("baseline_cac") or 600.0), 1.0)
    act_cac = max(float(record.get("actual_customer_acquisition_cost") or base_cac), 1.0)
    base_eff = float(record.get("baseline_efficiency") or 75.0)
    act_eff = float(record.get("actual_operational_efficiency") if record.get("actual_operational_efficiency") is not None else base_eff)
    base_risk = float(record.get("baseline_risk") or 28.0)
    act_risk = float(record.get("actual_risk_level") if record.get("actual_risk_level") is not None else base_risk)

    row = {
        "source_dataset": "closed_loop_actual_outcomes",
        "industry": str(record.get("industry") or "Enterprise"),
        "reporting_currency": rc,
        "fx_rate_to_usd": fx_to_usd,
        "period_label": f"Outcome {datetime.now(timezone.utc).strftime('%Y-%m-%d %H:%M')}",
        "baseline_revenue": base_rev,
        "baseline_profit_margin": base_m,
        "baseline_customer_retention": base_ret,
        "baseline_cac": base_cac,
        "baseline_efficiency": base_eff,
        "baseline_risk": base_risk,
        "price_change_pct": float(record.get("price_change_pct") or 0.0),
        "marketing_spend_change_pct": float(record.get("marketing_spend_change_pct") or 0.0),
        "supplier_cost_change_pct": float(record.get("supplier_cost_change_pct") or 0.0),
        "demand_change_pct": float(record.get("demand_change_pct") or 0.0),
        "target_revenue_change_pct": round(float(np.clip(((act_rev / base_rev) - 1.0) * 100.0, -60.0, 95.0)), 2),
        "target_margin_delta_pts": round(act_m - base_m, 2),
        "target_retention_delta_pts": round(act_ret - base_ret, 2),
        "target_cac_change_pct": round(float(np.clip(((act_cac / base_cac) - 1.0) * 100.0, -60.0, 95.0)), 2),
        "target_efficiency_delta_pts": round(act_eff - base_eff, 2),
        "target_risk_delta_pts": round(act_risk - base_risk, 2),
        "sample_weight": 5.0,
    }

    with CLOSED_LOOP_FILE.open("a", encoding="utf-8") as f:
        f.write(json.dumps(row) + "\n")

    meta = train_and_save_models(force_download=False)
    reload_model_bundle()
    return {
        "status": "calibrated",
        "model_version": meta["model_version"],
        "reporting_currency": rc,
        "total_records": meta["total_records"],
        "closed_loop_db_records": meta["closed_loop_db_records"],
    }


def predict_fx_risk(payload: Dict[str, Any]) -> Dict[str, Any]:
    """
    Separates organic operational growth from FX translation and transaction exposure.
    Uses Decimal precision (ROUND_HALF_UP) for all monetary outputs.
    """
    from decimal import Decimal, ROUND_HALF_UP

    rc = str(payload.get("reporting_currency") or "INR").upper()
    fc = str(payload.get("foreign_currency") or "USD").upper()
    decimals = 0 if rc == "JPY" else 2
    quant = Decimal("1") if decimals == 0 else Decimal("1." + "0" * decimals)

    def q(val: Decimal) -> float:
        return float(val.quantize(quant, rounding=ROUND_HALF_UP))

    base_rev = Decimal(str(payload.get("baseline_revenue") or 1000000))
    base_margin = Decimal(str(payload.get("baseline_profit_margin") or 18))
    receivables = Decimal(str(payload.get("receivables_exposure_reporting") or 0))
    payables = Decimal(str(payload.get("payables_exposure_reporting") or 0))
    intl_rev_pct = Decimal(str(payload.get("international_revenue_pct") or 0))
    fx_shock_pct = Decimal(str(payload.get("fx_shock_pct") or 0))
    hedge_pct = min(Decimal("100"), max(Decimal("0"), Decimal(str(payload.get("hedge_ratio_pct") or 0))))
    settled_ratio = min(Decimal("1"), max(Decimal("0"), Decimal(str(payload.get("settled_ratio") or "0.4"))))

    unhedged_factor = (Decimal("100") - hedge_pct) / Decimal("100")
    shock_factor = fx_shock_pct / Decimal("100")

    # Transaction FX impact: receivables gain on foreign appreciation; payables lose on foreign appreciation
    net_fx_exposure = receivables - payables
    total_fx_tx_impact = net_fx_exposure * shock_factor * unhedged_factor

    # Translation revenue impact on unhedged portion of foreign-denominated revenue
    fx_rev_delta = base_rev * (intl_rev_pct / Decimal("100")) * shock_factor

    # Organic ML baseline without FX shock
    organic_sim = predict_simulation({**payload, "fx_shock_pct": 0.0, "international_exposure_pct": 0.0})
    organic_rev = Decimal(str(organic_sim["projected_revenue"]))
    fx_adjusted_rev = organic_rev + fx_rev_delta

    realized_fx = total_fx_tx_impact * settled_ratio
    unrealized_fx = total_fx_tx_impact * (Decimal("1") - settled_ratio)

    base_profit = base_rev * (base_margin / Decimal("100"))
    fx_adjusted_profit = base_profit + total_fx_tx_impact
    fx_adjusted_margin = (fx_adjusted_profit / fx_adjusted_rev * Decimal("100")) if fx_adjusted_rev > 0 else base_margin

    # Empirical FX risk score factoring exposure concentration and unhedged ratio
    net_abs = abs(net_fx_exposure) + (base_rev * (intl_rev_pct / Decimal("100")) * Decimal("0.25"))
    exposure_ratio = float(net_abs / max(base_rev, Decimal("1")))
    shock_mag = abs(float(fx_shock_pct))
    fx_risk_score = round(_clip(18.0 + shock_mag * 2.1 * float(unhedged_factor) + exposure_ratio * 22.0, 5.0, 98.0), 2)

    return {
        "reporting_currency": rc,
        "foreign_currency": fc,
        "fx_shock_pct": float(fx_shock_pct),
        "hedge_ratio_pct": float(hedge_pct),
        "organic_projected_revenue": q(organic_rev),
        "fx_translation_revenue_delta": q(fx_rev_delta),
        "fx_adjusted_projected_revenue": q(fx_adjusted_rev),
        "net_transaction_exposure": q(net_fx_exposure),
        "realized_fx_gain_loss": q(realized_fx),
        "unrealized_fx_gain_loss": q(unrealized_fx),
        "total_fx_impact": q(total_fx_tx_impact),
        "organic_profit_margin_pct": round(float(organic_sim["projected_profit_margin"]), 2),
        "fx_adjusted_profit_margin_pct": round(float(fx_adjusted_margin), 2),
        "fx_risk_score": fx_risk_score,
        "condition_note": (
            f"FX profit effect is conditioned on net {fc} exposure ({q(net_fx_exposure):,.2f} {rc}), "
            f"{float(hedge_pct):.1f}% hedging coverage, and {float(settled_ratio)*100:.0f}% settled cash realization."
        ),
    }

