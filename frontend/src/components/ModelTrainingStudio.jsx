import { useState, useEffect } from "react";
import { API_BASE } from "../config/api";
import { BrainIcon, SparklesIcon, UploadIcon, RefreshIcon, ShieldIcon, CheckCircleIcon } from "../Icons";

const TARGET_LABELS = {
  target_revenue_change_pct: { title: "Revenue Growth %", unit: "%" },
  target_margin_delta_pts: { title: "Profit Margin Δ", unit: "pts" },
  target_retention_delta_pts: { title: "Customer Retention Δ", unit: "pts" },
  target_cac_change_pct: { title: "CAC Shift %", unit: "%" },
  target_efficiency_delta_pts: { title: "Operational Efficiency Δ", unit: "pts" },
  target_risk_delta_pts: { title: "Enterprise Risk Δ", unit: "pts" },
};

const SOURCE_META = {
  superstore_orders: { label: "Superstore Commercial B2B/B2C Orders", badge: "Retail & Wholesale", color: "#38BDF8" },
  telco_churn: { label: "IBM Telco Subscription Churn", badge: "SaaS & Retention", color: "#A78BFA" },
  advertising_spend: { label: "Multi-Channel Ad Spend vs Sales", badge: "Marketing ROI", color: "#F472B6" },
  postgres_actual_outcomes: { label: "PostgreSQL Closed-Loop Outcomes", badge: "Live Enterprise DB", color: "#34D399" },
  closed_loop_actual_outcomes: { label: "Verified Actual Outcomes Feedback", badge: "Online Calibration", color: "#10B981" },
};

export default function ModelTrainingStudio({ authFetch, flashMessage }) {
  const [status, setStatus] = useState(null);
  const [datasets, setDatasets] = useState(null);
  const [loading, setLoading] = useState(true);
  const [training, setTraining] = useState(false);
  const [uploading, setUploading] = useState(false);
  const [selectedFile, setSelectedFile] = useState(null);
  const [industryTag, setIndustryTag] = useState("Retail & Commerce");
  const [errorMsg, setErrorMsg] = useState("");

  const fetchMlOverview = async () => {
    setLoading(true);
    setErrorMsg("");
    try {
      const [statusRes, dsRes] = await Promise.all([
        authFetch(`${API_BASE}/ml/status`),
        authFetch(`${API_BASE}/ml/datasets?limit=10`),
      ]);
      if (statusRes.ok) {
        const sData = await statusRes.json();
        setStatus(sData);
      }
      if (dsRes.ok) {
        const dData = await dsRes.json();
        setDatasets(dData);
      }
    } catch (err) {
      setErrorMsg("Unable to reach ML Engine via backend proxy.");
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    fetchMlOverview();
  }, []);

  const handleRetrain = async (forceDownload = false) => {
    setTraining(true);
    setErrorMsg("");
    try {
      const res = await authFetch(`${API_BASE}/ml/train`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ force_download: forceDownload }),
      });
      const data = await res.json();
      if (!res.ok) {
        throw new Error(data.error || "Training failed");
      }
      setStatus(data);
      flashMessage?.(`Model retrained: ${data.model_version} (${data.total_records} real-world records)`);
      fetchMlOverview();
    } catch (err) {
      setErrorMsg(err.message);
    } finally {
      setTraining(false);
    }
  };

  const handleUploadTrain = async (e) => {
    e.preventDefault();
    if (!selectedFile) {
      setErrorMsg("Please select a .csv dataset file first.");
      return;
    }
    setUploading(true);
    setErrorMsg("");
    try {
      const formData = new FormData();
      formData.append("file", selectedFile);
      formData.append("industry", industryTag);

      const res = await authFetch(`${API_BASE}/ml/upload-train`, {
        method: "POST",
        body: formData,
      });
      const data = await res.json();
      if (!res.ok) {
        throw new Error(data.error || "CSV training failed");
      }
      if (data.metadata) setStatus(data.metadata);
      flashMessage?.(`Trained on ${data.extracted_records} records from ${data.uploaded_file}!`);
      setSelectedFile(null);
      fetchMlOverview();
    } catch (err) {
      setErrorMsg(err.message);
    } finally {
      setUploading(false);
    }
  };

  const isOnline = status && status.status !== "OFFLINE" && status.model_version;
  const targets = status?.targets || {};
  const importances = Object.entries(status?.feature_importances_pct || {}).slice(0, 8);
  const sources = Object.entries(status?.source_breakdown || {});
  const sampleRecords = datasets?.sample_records || [];

  return (
    <div className="tab-pane">
      {/* Header */}
      <div className="cinematic-tab-header">
        <div className="cinematic-header-left">
          <span className="cinematic-header-badge badge-scenario">🧠 REAL-WORLD ML TRAINING & CALIBRATION STUDIO</span>
          <h1 className="cinematic-header-title">
            Empirical Model <span className="gradient-text">Training Center</span>
          </h1>
          <p className="cinematic-header-sub">
            Multi-Target Ensemble (HistGradientBoosting + RandomForest + Ridge) trained on real-world commercial,
            subscription churn, advertising ROI, and closed-loop PostgreSQL ActualOutcome records.
          </p>
        </div>
        <div className="cinematic-header-actions" style={{ display: "flex", gap: "10px", alignItems: "center", flexWrap: "wrap" }}>
          <span
            style={{
              padding: "6px 12px",
              borderRadius: "999px",
              fontSize: "12px",
              fontWeight: 700,
              background: isOnline ? "rgba(16, 185, 129, 0.16)" : "rgba(239, 68, 68, 0.16)",
              color: isOnline ? "#34D399" : "#F87171",
              border: `1px solid ${isOnline ? "rgba(16, 185, 129, 0.4)" : "rgba(239, 68, 68, 0.4)"}`,
            }}
          >
            {isOnline ? `● ML ENGINE ONLINE (${status.model_version})` : "● ML ENGINE OFFLINE (Port 8000)"}
          </span>
          <button
            type="button"
            className="btn-primary"
            onClick={() => handleRetrain(false)}
            disabled={training || !isOnline}
            style={{ display: "inline-flex", alignItems: "center", gap: "6px" }}
          >
            <RefreshIcon size={15} />
            <span>{training ? "Retraining Ensemble..." : "Retrain Model Now"}</span>
          </button>
        </div>
      </div>

      {errorMsg && (
        <div className="alert-banner error" style={{ marginBottom: "18px" }}>
          <span>⚠️ {errorMsg}</span>
        </div>
      )}

      {/* Top KPI Summary */}
      <div className="dna-metric-grid" style={{ marginBottom: "22px" }}>
        <div className="dna-card highlight">
          <div className="dna-card-header">
            <span className="dna-card-title">Total Real-World Records</span>
            <span className="dna-card-badge badge-rev">Corpus</span>
          </div>
          <span className="dna-card-value">{isOnline ? (status.total_records || 0).toLocaleString() : "-"}</span>
          <div className="dna-bar-meta">
            <span className="dna-bar-label">Harmonized state-action-outcome transitions</span>
          </div>
        </div>

        <div className="dna-card highlight">
          <div className="dna-card-header">
            <span className="dna-card-title">Revenue Model R²</span>
            <span className="dna-card-badge badge-margin">Holdout 20%</span>
          </div>
          <span className="dna-card-value">
            {targets.target_revenue_change_pct ? `${(targets.target_revenue_change_pct.r2 * 100).toFixed(1)}%` : "-"}
          </span>
          <div className="dna-bar-meta">
            <span className="dna-bar-label">
              MAE: {targets.target_revenue_change_pct?.mae ?? "-"}% • RMSE: {targets.target_revenue_change_pct?.rmse ?? "-"}%
            </span>
          </div>
        </div>

        <div className="dna-card">
          <div className="dna-card-header">
            <span className="dna-card-title">Closed-Loop DB Outcomes</span>
            <span className="dna-card-badge badge-ret">Weight 5×</span>
          </div>
          <span className="dna-card-value">{isOnline ? status.closed_loop_db_records || 0 : "-"}</span>
          <div className="dna-bar-meta">
            <span className="dna-bar-label">Auto-ingested from ActualOutcome table</span>
          </div>
        </div>

        <div className="dna-card">
          <div className="dna-card-header">
            <span className="dna-card-title">Ensemble Architecture</span>
            <span className="dna-card-badge badge-dig">3-Model Stack</span>
          </div>
          <span className="dna-card-value" style={{ fontSize: "16px", lineHeight: 1.35 }}>
            HGB + RF + Ridge
          </span>
          <div className="dna-bar-meta">
            <span className="dna-bar-label">Last Trained: {status?.trained_at ? new Date(status.trained_at).toLocaleString() : "-"}</span>
          </div>
        </div>
      </div>

      {/* Main Two-Column Grid: Left = Sources & CSV Upload, Right = Metrics & Feature Importance */}
      <div style={{ display: "grid", gridTemplateColumns: "repeat(auto-fit, minmax(380px, 1fr))", gap: "20px", marginBottom: "24px" }}>
        {/* Dataset Provenance & Upload CSV */}
        <div className="card" style={{ padding: "20px", borderRadius: "16px", background: "var(--card-bg)", border: "1px solid var(--border-color)" }}>
          <div style={{ display: "flex", alignItems: "center", gap: "8px", marginBottom: "14px" }}>
            <BrainIcon size={18} color="#A78BFA" />
            <h3 style={{ margin: 0 }}>Real-World Dataset Breakdown</h3>
          </div>

          {loading ? (
            <p className="empty-text">Loading training corpus...</p>
          ) : sources.length === 0 ? (
            <p className="empty-text">Start the Python ML Engine (`ai-engine`) on port 8000 to inspect dataset sources.</p>
          ) : (
            <div style={{ display: "flex", flexDirection: "column", gap: "10px", marginBottom: "20px" }}>
              {sources.map(([key, count]) => {
                const meta = SOURCE_META[key] || {
                  label: key.replace("custom_csv:", "Uploaded CSV: "),
                  badge: "Custom CSV",
                  color: "#38BDF8",
                };
                const pct = status?.total_records ? Math.round((count / status.total_records) * 100) : 0;
                return (
                  <div
                    key={key}
                    style={{
                      padding: "12px 14px",
                      borderRadius: "12px",
                      background: "rgba(255,255,255,0.03)",
                      border: "1px solid rgba(255,255,255,0.07)",
                    }}
                  >
                    <div style={{ display: "flex", justifyContent: "space-between", alignItems: "center", marginBottom: "6px" }}>
                      <strong style={{ fontSize: "13px" }}>{meta.label}</strong>
                      <span style={{ fontSize: "11px", padding: "2px 8px", borderRadius: "999px", background: "rgba(139,92,246,0.18)", color: meta.color, fontWeight: 700 }}>
                        {count} records ({pct}%)
                      </span>
                    </div>
                    <div style={{ height: "6px", borderRadius: "999px", background: "rgba(255,255,255,0.07)", overflow: "hidden" }}>
                      <div style={{ width: `${Math.max(4, pct)}%`, height: "100%", background: meta.color }} />
                    </div>
                  </div>
                );
              })}
            </div>
          )}

          {/* Upload Custom Real-World CSV for Training */}
          <form
            onSubmit={handleUploadTrain}
            style={{
              padding: "16px",
              borderRadius: "12px",
              background: "rgba(56, 189, 248, 0.06)",
              border: "1px dashed rgba(56, 189, 248, 0.35)",
            }}
          >
            <div style={{ display: "flex", alignItems: "center", gap: "8px", marginBottom: "8px" }}>
              <UploadIcon size={16} color="#38BDF8" />
              <strong style={{ fontSize: "14px" }}>Train Model with Your Own Real-World CSV</strong>
            </div>
            <p style={{ fontSize: "12px", opacity: 0.8, marginBottom: "12px" }}>
              Supports KPI time-series CSVs (<code>Revenue, ProfitMargin, CustomerRetention, CustomerAcquisitionCost</code>)
              or commercial order CSVs (<code>Order Date, Sales, Profit, Quantity, Discount</code>).
            </p>
            <div style={{ display: "flex", flexDirection: "column", gap: "10px" }}>
              <input
                type="text"
                value={industryTag}
                onChange={(e) => setIndustryTag(e.target.value)}
                placeholder="Industry / Sector (e.g., Retail, SaaS)"
                className="form-input"
              />
              <input
                type="file"
                accept=".csv"
                onChange={(e) => setSelectedFile(e.target.files?.[0] || null)}
                style={{ fontSize: "12px" }}
              />
              <button
                type="submit"
                className="btn-primary"
                disabled={uploading || !selectedFile || !isOnline}
                style={{ display: "inline-flex", alignItems: "center", justifyContent: "center", gap: "6px" }}
              >
                <SparklesIcon size={15} />
                <span>{uploading ? "Ingesting & Training..." : "Upload CSV & Retrain Model"}</span>
              </button>
            </div>
          </form>
        </div>

        {/* Permutation Feature Importance + Per-Target Accuracy */}
        <div className="card" style={{ padding: "20px", borderRadius: "16px", background: "var(--card-bg)", border: "1px solid var(--border-color)" }}>
          <div style={{ display: "flex", alignItems: "center", gap: "8px", marginBottom: "14px" }}>
            <ShieldIcon size={18} color="#34D399" />
            <h3 style={{ margin: 0 }}>Learned Feature Importances (Holdout Permutation)</h3>
          </div>

          {importances.length === 0 ? (
            <p className="empty-text">No feature importance telemetry available yet.</p>
          ) : (
            <div style={{ display: "flex", flexDirection: "column", gap: "10px", marginBottom: "20px" }}>
              {importances.map(([feat, pct]) => (
                <div key={feat}>
                  <div style={{ display: "flex", justifyContent: "space-between", fontSize: "12px", marginBottom: "4px" }}>
                    <span style={{ fontFamily: "monospace" }}>{feat}</span>
                    <strong style={{ color: "#38BDF8" }}>{pct.toFixed(1)}%</strong>
                  </div>
                  <div style={{ height: "7px", borderRadius: "999px", background: "rgba(255,255,255,0.07)", overflow: "hidden" }}>
                    <div
                      style={{
                        width: `${Math.min(100, Math.max(3, pct * 1.6))}%`,
                        height: "100%",
                        background: "linear-gradient(90deg, #8B5CF6, #06B6D4)",
                      }}
                    />
                  </div>
                </div>
              ))}
            </div>
          )}

          <h4 style={{ margin: "12px 0 10px 0", fontSize: "13px", textTransform: "uppercase", letterSpacing: "0.05em", opacity: 0.8 }}>
            6-Target Validation Metrics (80/20 Split)
          </h4>
          <div style={{ display: "grid", gridTemplateColumns: "repeat(auto-fit, minmax(170px, 1fr))", gap: "10px" }}>
            {Object.entries(targets).map(([tKey, m]) => {
              const info = TARGET_LABELS[tKey] || { title: tKey, unit: "" };
              return (
                <div
                  key={tKey}
                  style={{
                    padding: "10px 12px",
                    borderRadius: "10px",
                    background: "rgba(255,255,255,0.03)",
                    border: "1px solid rgba(255,255,255,0.08)",
                  }}
                >
                  <div style={{ fontSize: "12px", fontWeight: 700, marginBottom: "4px" }}>{info.title}</div>
                  <div style={{ fontSize: "18px", fontWeight: 800, color: m.r2 >= 0.65 ? "#34D399" : "#FBBF24" }}>
                    R² {m.r2.toFixed(3)}
                  </div>
                  <div style={{ fontSize: "11px", opacity: 0.75 }}>
                    MAE {m.mae} {info.unit} • RMSE {m.rmse}
                  </div>
                </div>
              );
            })}
          </div>
        </div>
      </div>

      {/* Real-World Sample Training Records Inspector */}
      <div className="sub-section">
        <div style={{ display: "flex", alignItems: "center", gap: "8px", marginBottom: "10px" }}>
          <CheckCircleIcon size={17} color="#34D399" />
          <h3 style={{ margin: 0 }}>Real-World Training Corpus Sample ({sampleRecords.length} preview rows)</h3>
        </div>
        {sampleRecords.length === 0 ? (
          <p className="empty-text">No sample records loaded.</p>
        ) : (
          <div style={{ overflowX: "auto" }}>
            <table className="data-table">
              <thead>
                <tr>
                  <th>Source Dataset</th>
                  <th>Industry</th>
                  <th>Period</th>
                  <th>Price Δ%</th>
                  <th>Mktg Δ%</th>
                  <th>Supplier Δ%</th>
                  <th>Demand Δ%</th>
                  <th>Observed Rev Δ%</th>
                  <th>Observed Margin Δ</th>
                </tr>
              </thead>
              <tbody>
                {sampleRecords.map((r, idx) => (
                  <tr key={idx}>
                    <td><strong>{r.source_dataset}</strong></td>
                    <td>{r.industry}</td>
                    <td>{r.period_label}</td>
                    <td>{r.price_change_pct}%</td>
                    <td>{r.marketing_spend_change_pct}%</td>
                    <td>{r.supplier_cost_change_pct}%</td>
                    <td>{r.demand_change_pct}%</td>
                    <td className="text-highlight">{r.target_revenue_change_pct > 0 ? `+${r.target_revenue_change_pct}%` : `${r.target_revenue_change_pct}%`}</td>
                    <td>{r.target_margin_delta_pts > 0 ? `+${r.target_margin_delta_pts}` : r.target_margin_delta_pts} pts</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </div>
    </div>
  );
}
