"""
TwinIQ Cognitive ML Engine — FastAPI Service
Serves real-world trained ML predictions, Monte Carlo risk analysis,
time-series forecasting, closed-loop calibration, and live CSV training.
"""

from __future__ import annotations

import json
import re
from pathlib import Path
from typing import Any, Dict, List, Optional

import pandas as pd
from fastapi import FastAPI, File, Form, HTTPException, UploadFile
from fastapi.middleware.cors import CORSMiddleware
from pydantic import BaseModel, Field

from data.fetch_real_datasets import PROCESSED_DIR
from ml.predictor import (
    append_closed_loop_calibration,
    forecast_time_series,
    get_model_bundle,
    predict_fx_risk,
    predict_recommendation,
    predict_simulation,
    reload_model_bundle,
)
from ml.memory import analyze_decision_memory
from ml.trainer import (
    CUSTOM_DATA_DIR,
    METADATA_PATH,
    parse_uploaded_csv_to_records,
    train_and_save_models,
)

app = FastAPI(
    title="TwinIQ Cognitive ML Engine",
    description="Real-world trained ensemble engine for business digital twin simulation, optimization, forecasting, and closed-loop calibration.",
    version="2.0.0",
)

app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_credentials=True,
    allow_methods=["*"],
    allow_headers=["*"],
)


class SimulationPayload(BaseModel):
    industry: Optional[str] = "General Enterprise"
    scenario_type: Optional[str] = "MULTI_LEVER"
    operating_currency: str = "INR"
    reporting_currency: str = "INR"
    fx_rate_to_usd: float = 1.0
    fx_shock_pct: float = 0.0
    international_exposure_pct: float = 0.0
    baseline_revenue: float = Field(..., gt=0)
    baseline_profit_margin: float = 15.0
    baseline_customer_retention: float = 80.0
    baseline_cac: float = 600.0
    baseline_efficiency: float = 75.0
    baseline_risk: float = 28.0
    price_change_pct: float = 0.0
    marketing_spend_change_pct: float = 0.0
    supplier_cost_change_pct: float = 0.0
    demand_change_pct: float = 0.0


class ForecastPayload(BaseModel):
    industry: Optional[str] = "General Enterprise"
    metric: str = "revenue"
    horizon_days: int = 90
    operating_currency: str = "INR"
    reporting_currency: str = "INR"
    fx_rate_to_usd: float = 1.0
    baseline_revenue: float = 1250000.0
    baseline_profit_margin: float = 20.0
    baseline_customer_retention: float = 82.0
    baseline_cac: float = 850.0
    baseline_efficiency: float = 75.0
    baseline_risk: float = 28.0
    snapshots: List[Dict[str, Any]] = Field(default_factory=list)


class CalibrationPayload(BaseModel):
    industry: Optional[str] = "General Enterprise"
    reporting_currency: str = "INR"
    fx_rate_to_usd: float = 1.0
    baseline_revenue: float
    baseline_profit_margin: float = 15.0
    baseline_customer_retention: float = 80.0
    baseline_cac: float = 600.0
    baseline_efficiency: float = 75.0
    baseline_risk: float = 28.0
    price_change_pct: float = 0.0
    marketing_spend_change_pct: float = 0.0
    supplier_cost_change_pct: float = 0.0
    demand_change_pct: float = 0.0
    actual_revenue: float
    actual_profit_margin: Optional[float] = None
    actual_customer_retention: Optional[float] = None
    actual_customer_acquisition_cost: Optional[float] = None
    actual_operational_efficiency: Optional[float] = None
    actual_risk_level: Optional[float] = None


class FxSimulationPayload(BaseModel):
    industry: Optional[str] = "General Enterprise"
    reporting_currency: str = "INR"
    foreign_currency: str = "USD"
    fx_rate_to_usd: float = 1.0
    baseline_revenue: float = Field(..., gt=0)
    baseline_profit_margin: float = 18.0
    baseline_customer_retention: float = 80.0
    baseline_cac: float = 600.0
    baseline_efficiency: float = 75.0
    baseline_risk: float = 28.0
    receivables_exposure_reporting: float = 0.0
    payables_exposure_reporting: float = 0.0
    international_revenue_pct: float = 0.0
    fx_shock_pct: float = 5.0
    hedge_ratio_pct: float = 25.0
    settled_ratio: float = 0.4


class TrainRequest(BaseModel):
    force_download: bool = False


class MemoryQueryPayload(BaseModel):
    industry: Optional[str] = "General Enterprise"
    scenario_type: Optional[str] = "MULTI_LEVER"
    baseline_revenue: float = 1000000.0
    baseline_profit_margin: float = 15.0
    baseline_customer_retention: float = 80.0
    baseline_cac: float = 600.0
    baseline_efficiency: float = 75.0
    baseline_risk: float = 28.0
    price_change_pct: float = 0.0
    marketing_spend_change_pct: float = 0.0
    supplier_cost_change_pct: float = 0.0
    demand_change_pct: float = 0.0
    top_k: int = 4
    history_records: List[Dict[str, Any]] = Field(default_factory=list)


@app.on_event("startup")
def _warmup_model() -> None:
    get_model_bundle()


@app.get("/health")
def health() -> Dict[str, Any]:
    bundle = get_model_bundle()
    meta = bundle["metadata"]
    return {
        "status": "UP",
        "model_version": meta.get("model_version"),
        "total_records": meta.get("total_records"),
    }


@app.get("/api/ml/status")
def get_status() -> Dict[str, Any]:
    bundle = get_model_bundle()
    return bundle["metadata"]


@app.get("/api/ml/datasets")
def get_datasets(limit: int = 12) -> Dict[str, Any]:
    corpus_csv = PROCESSED_DIR / "real_world_training_records.csv"
    reg_path = PROCESSED_DIR / "dataset_registry.json"
    registry = json.loads(reg_path.read_text(encoding="utf-8")) if reg_path.exists() else {}

    sample_rows: List[Dict[str, Any]] = []
    if corpus_csv.exists():
        df = pd.read_csv(corpus_csv)
        # Take balanced sample across sources
        parts = []
        per_src = max(2, limit // max(df["source_dataset"].nunique(), 1))
        for _, grp in df.groupby("source_dataset"):
            parts.append(grp.head(per_src))
        if parts:
            sample_df = pd.concat(parts, ignore_index=True).head(limit)
            sample_rows = sample_df.to_dict(orient="records")

    return {
        "registry": registry,
        "sample_records": sample_rows,
    }


@app.post("/api/ml/simulate")
def simulate(payload: SimulationPayload) -> Dict[str, Any]:
    return predict_simulation(payload.model_dump())


@app.post("/api/ml/recommend")
def recommend(payload: SimulationPayload) -> Dict[str, Any]:
    return predict_recommendation(payload.model_dump())


@app.post("/api/ml/forecast")
def forecast(payload: ForecastPayload) -> Dict[str, Any]:
    return forecast_time_series(payload.model_dump())


@app.post("/api/ml/train")
def retrain(req: TrainRequest) -> Dict[str, Any]:
    metadata = train_and_save_models(force_download=req.force_download)
    reload_model_bundle()
    return metadata


@app.post("/api/ml/calibrate")
def calibrate(payload: CalibrationPayload) -> Dict[str, Any]:
    return append_closed_loop_calibration(payload.model_dump())


@app.post("/api/ml/fx-simulate")
def simulate_fx(payload: FxSimulationPayload) -> Dict[str, Any]:
    return predict_fx_risk(payload.model_dump())


@app.post("/api/ml/memory/retrieve")
def retrieve_memory(payload: MemoryQueryPayload) -> Dict[str, Any]:
    return analyze_decision_memory(payload.model_dump())


@app.post("/api/ml/upload-train")
async def upload_and_train(
    file: UploadFile = File(...),
    industry: str = Form("Custom Enterprise"),
) -> Dict[str, Any]:
    if not file.filename or not file.filename.lower().endswith(".csv"):
        raise HTTPException(status_code=400, detail="Only .csv files are supported for training.")

    CUSTOM_DATA_DIR.mkdir(parents=True, exist_ok=True)
    safe_name = re.sub(r"[^a-zA-Z0-9._-]", "_", Path(file.filename).name)
    dest = CUSTOM_DATA_DIR / safe_name
    content = await file.read()
    if not content:
        raise HTTPException(status_code=400, detail="Uploaded CSV file is empty.")
    dest.write_bytes(content)

    parsed = parse_uploaded_csv_to_records(dest, industry_override=industry)
    if parsed.empty:
        dest.unlink(missing_ok=True)
        raise HTTPException(
            status_code=400,
            detail="Could not extract sequential training records from CSV. Ensure at least 2 rows with Revenue & ProfitMargin (or Sales, Profit, Order Date).",
        )

    metadata = train_and_save_models(force_download=False)
    reload_model_bundle()
    return {
        "uploaded_file": safe_name,
        "extracted_records": int(len(parsed)),
        "metadata": metadata,
    }


if __name__ == "__main__":
    import uvicorn
    uvicorn.run("main:app", host="0.0.0.0", port=8000, reload=False)
