import { useState, useEffect } from "react";
import { API_BASE } from "../config/api";
import { BrainIcon, SparklesIcon, ShieldIcon, CheckCircleIcon } from "../Icons";

const SCENARIO_OPTIONS = [
  { value: "PRICE_CHANGE", label: "Product Price Change (%)", min: -25, max: 35, defaultVal: 15 },
  { value: "MARKETING_CHANGE", label: "Marketing Spend Change (%)", min: -50, max: 100, defaultVal: 25 },
  { value: "SUPPLIER_COST_CHANGE", label: "Supplier Cost Shift (%)", min: -30, max: 40, defaultVal: 12 },
  { value: "DEMAND_SHOCK", label: "Market Demand Shock (%)", min: -35, max: 40, defaultVal: -10 },
];

export default function DecisionMemoryView({ businessId, authFetch, flashMessage }) {
  const [overview, setOverview] = useState(null);
  const [retrieval, setRetrieval] = useState(null);
  const [loading, setLoading] = useState(true);
  const [retrieving, setRetrieving] = useState(false);

  // Proposed strategy query controls (defaults to +15% price increase example)
  const [queryType, setQueryType] = useState("PRICE_CHANGE");
  const [queryValue, setQueryValue] = useState(15);
  const [filterStatus, setFilterStatus] = useState("ALL");

  // Log custom lesson form
  const [showAddForm, setShowAddForm] = useState(false);
  const [newMemory, setNewMemory] = useState({
    strategyTitle: "",
    scenarioType: "PRICE_CHANGE",
    priceChangePercent: 12,
    marketingSpendChangePercent: 0,
    supplierCostChangePercent: 0,
    demandChangePercent: 0,
    revenueDeltaPercent: 3.5,
    marginDeltaPts: 1.5,
    retentionDeltaPts: -2.5,
    outcomeStatus: "UNSUCCESSFUL",
    lessonLearned: "",
    recommendedAdjustment: "",
  });

  const loadOverview = async () => {
    if (!businessId) return;
    setLoading(true);
    try {
      const res = await authFetch(`${API_BASE}/businesses/${businessId}/memory`);
      if (res.ok) {
        setOverview(await res.json());
      }
    } finally {
      setLoading(false);
    }
  };

  const runSimilarityRetrieve = async (scType = queryType, val = queryValue) => {
    if (!businessId) return;
    setRetrieving(true);
    try {
      const payload = {
        scenarioType: scType,
        priceChangePercent: scType === "PRICE_CHANGE" ? val : 0,
        marketingSpendChangePercent: scType === "MARKETING_CHANGE" ? val : 0,
        supplierCostChangePercent: scType === "SUPPLIER_COST_CHANGE" ? val : 0,
        demandChangePercent: scType === "DEMAND_SHOCK" ? val : 0,
      };
      const res = await authFetch(`${API_BASE}/businesses/${businessId}/memory/retrieve`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
      if (res.ok) {
        setRetrieval(await res.json());
      }
    } finally {
      setRetrieving(false);
    }
  };

  useEffect(() => {
    loadOverview();
  }, [businessId]);

  useEffect(() => {
    const t = setTimeout(() => {
      runSimilarityRetrieve(queryType, queryValue);
    }, 180);
    return () => clearTimeout(t);
  }, [businessId, queryType, queryValue]);

  const handleCreateMemory = async (e) => {
    e.preventDefault();
    try {
      const res = await authFetch(`${API_BASE}/businesses/${businessId}/memory`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(newMemory),
      });
      if (res.ok) {
        flashMessage?.("Historical decision & lesson learned archived in organizational memory.");
        setShowAddForm(false);
        setNewMemory({ ...newMemory, strategyTitle: "", lessonLearned: "", recommendedAdjustment: "" });
        await loadOverview();
        await runSimilarityRetrieve(queryType, queryValue);
      }
    } catch (err) {
      flashMessage?.("Failed to log decision memory.");
    }
  };

  const summary = overview?.summary || {};
  const records = overview?.records || [];
  const patterns = retrieval?.behaviour_patterns || overview?.behaviour_patterns || [];
  const precedents = retrieval?.similar_precedents || [];
  const analogues = retrieval?.real_world_analogues || [];
  const filteredRecords = records.filter((r) => filterStatus === "ALL" || r.outcome_status === filterStatus);

  const sev = retrieval?.advisory_severity || "INFO";
  const sevColors = {
    WARNING: { bg: "rgba(239, 68, 68, 0.12)", border: "rgba(239, 68, 68, 0.45)", text: "#FCA5A5", badge: "#EF4444" },
    CAUTION: { bg: "rgba(245, 158, 11, 0.12)", border: "rgba(245, 158, 11, 0.45)", text: "#FDE68A", badge: "#F59E0B" },
    POSITIVE: { bg: "rgba(16, 185, 129, 0.12)", border: "rgba(16, 185, 129, 0.45)", text: "#6EE7B7", badge: "#10B981" },
    INFO: { bg: "rgba(56, 189, 248, 0.12)", border: "rgba(56, 189, 248, 0.4)", text: "#BAE6FD", badge: "#38BDF8" },
  }[sev] || { bg: "rgba(56,189,248,0.12)", border: "rgba(56,189,248,0.4)", text: "#BAE6FD", badge: "#38BDF8" };

  const activeOpt = SCENARIO_OPTIONS.find((o) => o.value === queryType) || SCENARIO_OPTIONS[0];

  return (
    <div className="tab-pane">
      {/* Header */}
      <div className="cinematic-tab-header">
        <div className="cinematic-header-left">
          <span className="cinematic-header-badge badge-scenario">🧬 ORGANIZATIONAL DECISION MEMORY & PRECEDENT RECALL</span>
          <h1 className="cinematic-header-title">
            Historical Decision <span className="gradient-text">Memory & Lessons Learned</span>
          </h1>
          <p className="cinematic-header-sub">
            Similarity-based retrieval of past business situations, successful vs. unsuccessful strategy records,
            and mined organizational behaviour patterns that guide every new strategic proposal.
          </p>
        </div>
        <div className="cinematic-header-actions">
          <button
            type="button"
            className="btn-primary"
            onClick={() => setShowAddForm((p) => !p)}
          >
            {showAddForm ? "Close Form" : "+ Log Historical Lesson"}
          </button>
        </div>
      </div>

      {/* Summary KPIs */}
      <div className="dna-metric-grid" style={{ marginBottom: "20px" }}>
        <div className="dna-card highlight">
          <div className="dna-card-header">
            <span className="dna-card-title">Archived Decisions</span>
            <span className="dna-card-badge badge-rev">Memory</span>
          </div>
          <span className="dna-card-value">{summary.total_records ?? records.length}</span>
          <div className="dna-bar-meta"><span className="dna-bar-label">Indexed strategic episodes</span></div>
        </div>
        <div className="dna-card highlight">
          <div className="dna-card-header">
            <span className="dna-card-title">Successful Strategies</span>
            <span className="dna-card-badge badge-ret">Wins</span>
          </div>
          <span className="dna-card-value" style={{ color: "#34D399" }}>{summary.successful_count ?? 0}</span>
          <div className="dna-bar-meta"><span className="dna-bar-label">Success rate: {summary.success_rate_percent ?? 0}%</span></div>
        </div>
        <div className="dna-card">
          <div className="dna-card-header">
            <span className="dna-card-title">Unsuccessful Strategies</span>
            <span className="dna-card-badge badge-risk-high">Warnings</span>
          </div>
          <span className="dna-card-value" style={{ color: "#F87171" }}>{summary.unsuccessful_count ?? 0}</span>
          <div className="dna-bar-meta"><span className="dna-bar-label">Negative retention/margin lessons</span></div>
        </div>
        <div className="dna-card">
          <div className="dna-card-header">
            <span className="dna-card-title">Behaviour Patterns</span>
            <span className="dna-card-badge badge-dig">Mined</span>
          </div>
          <span className="dna-card-value">{patterns.length}</span>
          <div className="dna-bar-meta"><span className="dna-bar-label">Empirical organizational tendencies</span></div>
        </div>
      </div>

      {/* Add Custom Historical Memory Drawer */}
      {showAddForm && (
        <form
          onSubmit={handleCreateMemory}
          className="card"
          style={{
            padding: "20px",
            borderRadius: "16px",
            marginBottom: "22px",
            background: "var(--card-bg)",
            border: "1px solid rgba(139, 92, 246, 0.35)",
          }}
        >
          <h3 style={{ marginTop: 0 }}>Archive Historical Strategy & Lesson Learned</h3>
          <div style={{ display: "grid", gridTemplateColumns: "repeat(auto-fit, minmax(210px, 1fr))", gap: "12px", marginBottom: "12px" }}>
            <input
              required
              placeholder="Strategy Title (e.g., Q3 +15% Price Hike)"
              value={newMemory.strategyTitle}
              onChange={(e) => setNewMemory({ ...newMemory, strategyTitle: e.target.value })}
              className="form-input"
            />
            <select
              value={newMemory.scenarioType}
              onChange={(e) => setNewMemory({ ...newMemory, scenarioType: e.target.value })}
              className="form-input"
            >
              {SCENARIO_OPTIONS.map((o) => <option key={o.value} value={o.value}>{o.value}</option>)}
            </select>
            <select
              value={newMemory.outcomeStatus}
              onChange={(e) => setNewMemory({ ...newMemory, outcomeStatus: e.target.value })}
              className="form-input"
            >
              <option value="SUCCESS">SUCCESS</option>
              <option value="PARTIAL_SUCCESS">PARTIAL_SUCCESS</option>
              <option value="UNSUCCESSFUL">UNSUCCESSFUL</option>
            </select>
            <input
              type="number"
              step="0.5"
              placeholder="Price Change %"
              value={newMemory.priceChangePercent}
              onChange={(e) => setNewMemory({ ...newMemory, priceChangePercent: Number(e.target.value) })}
              className="form-input"
            />
            <input
              type="number"
              step="0.5"
              placeholder="Realized Revenue Δ%"
              value={newMemory.revenueDeltaPercent}
              onChange={(e) => setNewMemory({ ...newMemory, revenueDeltaPercent: Number(e.target.value) })}
              className="form-input"
            />
            <input
              type="number"
              step="0.1"
              placeholder="Realized Retention Δ pts"
              value={newMemory.retentionDeltaPts}
              onChange={(e) => setNewMemory({ ...newMemory, retentionDeltaPts: Number(e.target.value) })}
              className="form-input"
            />
          </div>
          <div style={{ display: "grid", gridTemplateColumns: "1fr 1fr", gap: "12px", marginBottom: "12px" }}>
            <textarea
              required
              rows={2}
              placeholder="Lesson Learned (e.g., Retention fell -4.2 pts after unsegmented +15% price increase)"
              value={newMemory.lessonLearned}
              onChange={(e) => setNewMemory({ ...newMemory, lessonLearned: e.target.value })}
              className="form-input"
            />
            <textarea
              rows={2}
              placeholder="Recommended Future Adjustment (e.g., Use segmented pricing or cap increase at +7%)"
              value={newMemory.recommendedAdjustment}
              onChange={(e) => setNewMemory({ ...newMemory, recommendedAdjustment: e.target.value })}
              className="form-input"
            />
          </div>
          <button type="submit" className="btn-primary">Save to Organizational Memory</button>
        </form>
      )}

      {/* Interactive Similarity Retrieval Sandbox */}
      <div
        className="card"
        style={{
          padding: "20px",
          borderRadius: "16px",
          background: "var(--card-bg)",
          border: "1px solid var(--border-color)",
          marginBottom: "22px",
        }}
      >
        <div style={{ display: "flex", justifyContent: "space-between", alignItems: "center", flexWrap: "wrap", gap: "12px", marginBottom: "16px" }}>
          <div style={{ display: "flex", alignItems: "center", gap: "8px" }}>
            <SparklesIcon size={18} color="#A78BFA" />
            <h3 style={{ margin: 0 }}>Test a Proposed Strategy Against Historical Memory</h3>
          </div>
          <span style={{ fontSize: "12px", opacity: 0.75 }}>
            {retrieving ? "Searching organizational memory..." : "Live Similarity Retrieval Active"}
          </span>
        </div>

        <div style={{ display: "grid", gridTemplateColumns: "repeat(auto-fit, minmax(260px, 1fr))", gap: "16px", marginBottom: "16px" }}>
          <div>
            <label style={{ display: "block", fontSize: "12px", marginBottom: "6px", opacity: 0.85 }}>Proposed Strategic Lever</label>
            <select
              value={queryType}
              onChange={(e) => {
                const nextType = e.target.value;
                const opt = SCENARIO_OPTIONS.find((o) => o.value === nextType);
                setQueryType(nextType);
                if (opt) setQueryValue(opt.defaultVal);
              }}
              className="form-input"
            >
              {SCENARIO_OPTIONS.map((o) => (
                <option key={o.value} value={o.value}>{o.label}</option>
              ))}
            </select>
          </div>
          <div>
            <div style={{ display: "flex", justifyContent: "space-between", fontSize: "12px", marginBottom: "6px" }}>
              <span>Proposed Magnitude</span>
              <strong style={{ color: "#38BDF8" }}>{queryValue >= 0 ? `+${queryValue}%` : `${queryValue}%`}</strong>
            </div>
            <input
              type="range"
              min={activeOpt.min}
              max={activeOpt.max}
              step="1"
              value={queryValue}
              onChange={(e) => setQueryValue(Number(e.target.value))}
              className="range-slider"
            />
          </div>
        </div>

        {/* TwinIQ Contextual Advisory Banner */}
        {retrieval && (
          <div
            style={{
              padding: "16px 18px",
              borderRadius: "12px",
              background: sevColors.bg,
              border: `1px solid ${sevColors.border}`,
              marginBottom: "18px",
            }}
          >
            <div style={{ display: "flex", alignItems: "center", gap: "8px", marginBottom: "6px" }}>
              <span
                style={{
                  fontSize: "11px",
                  fontWeight: 800,
                  padding: "2px 8px",
                  borderRadius: "999px",
                  background: sevColors.badge,
                  color: "#090D16",
                }}
              >
                {sev}
              </span>
              <strong style={{ fontSize: "15px", color: sevColors.text }}>{retrieval.advisory_headline}</strong>
            </div>
            <p style={{ margin: "6px 0", fontSize: "14px", lineHeight: 1.5 }}>{retrieval.advisory_message}</p>
            {retrieval.suggested_alternative && (
              <div style={{ fontSize: "13px", opacity: 0.9, marginTop: "6px" }}>
                <strong>Suggested Strategy Adjustment:</strong> {retrieval.suggested_alternative}
              </div>
            )}
          </div>
        )}

        {/* Top Similar Precedents */}
        <h4 style={{ margin: "0 0 10px 0", fontSize: "13px", textTransform: "uppercase", letterSpacing: "0.05em", opacity: 0.8 }}>
          Most Similar Previous Business Situations ({precedents.length})
        </h4>
        <div style={{ display: "grid", gridTemplateColumns: "repeat(auto-fit, minmax(290px, 1fr))", gap: "12px" }}>
          {precedents.map((p, idx) => (
            <div
              key={idx}
              style={{
                padding: "14px",
                borderRadius: "12px",
                background: "rgba(255,255,255,0.03)",
                border: "1px solid rgba(255,255,255,0.08)",
              }}
            >
              <div style={{ display: "flex", justifyContent: "space-between", alignItems: "center", gap: "8px", marginBottom: "8px" }}>
                <span style={{ fontSize: "11px", fontWeight: 700, padding: "2px 8px", borderRadius: "999px", background: "rgba(56,189,248,0.16)", color: "#38BDF8" }}>
                  {p.similarity_score}% Match
                </span>
                <span
                  style={{
                    fontSize: "11px",
                    fontWeight: 700,
                    padding: "2px 8px",
                    borderRadius: "999px",
                    background: p.outcome_status === "SUCCESS" ? "rgba(16,185,129,0.18)" : "rgba(239,68,68,0.18)",
                    color: p.outcome_status === "SUCCESS" ? "#34D399" : "#F87171",
                  }}
                >
                  {p.outcome_status}
                </span>
              </div>
              <div style={{ fontWeight: 700, fontSize: "14px", marginBottom: "6px" }}>{p.strategy_title}</div>
              <div style={{ display: "flex", gap: "10px", fontSize: "12px", marginBottom: "8px", flexWrap: "wrap" }}>
                <span>Rev: <strong style={{ color: p.revenue_delta_percent >= 0 ? "#34D399" : "#F87171" }}>{p.revenue_delta_percent >= 0 ? `+${p.revenue_delta_percent}%` : `${p.revenue_delta_percent}%`}</strong></span>
                <span>Margin: <strong>{p.margin_delta_pts >= 0 ? `+${p.margin_delta_pts}` : p.margin_delta_pts} pts</strong></span>
                <span>Retention: <strong style={{ color: p.retention_delta_pts >= 0 ? "#34D399" : "#F87171" }}>{p.retention_delta_pts >= 0 ? `+${p.retention_delta_pts}` : p.retention_delta_pts} pts</strong></span>
              </div>
              <div style={{ fontSize: "12px", opacity: 0.85, lineHeight: 1.45 }}>{p.lesson_learned}</div>
            </div>
          ))}
        </div>

        {analogues.length > 0 && (
          <div style={{ marginTop: "16px" }}>
            <h4 style={{ margin: "0 0 8px 0", fontSize: "12px", textTransform: "uppercase", letterSpacing: "0.05em", opacity: 0.75 }}>
              Cross-Industry Real-World Analogues (from 948-Record Training Corpus)
            </h4>
            <div style={{ display: "grid", gridTemplateColumns: "repeat(auto-fit, minmax(250px, 1fr))", gap: "10px" }}>
              {analogues.map((a, i) => (
                <div key={i} style={{ padding: "10px 12px", borderRadius: "10px", background: "rgba(139,92,246,0.08)", border: "1px solid rgba(139,92,246,0.22)", fontSize: "12px" }}>
                  <div style={{ display: "flex", justifyContent: "space-between", marginBottom: "4px" }}>
                    <strong>{a.source_dataset}</strong>
                    <span style={{ color: "#C4B5FD", fontWeight: 700 }}>{a.similarity_score}% Match</span>
                  </div>
                  <div style={{ opacity: 0.8 }}>{a.industry} • {a.period_label}</div>
                  <div style={{ marginTop: "4px" }}>
                    Observed: Rev {a.observed_revenue_delta_pct >= 0 ? `+${a.observed_revenue_delta_pct}%` : `${a.observed_revenue_delta_pct}%`} • Margin {a.observed_margin_delta_pts >= 0 ? `+${a.observed_margin_delta_pts}` : a.observed_margin_delta_pts} pts
                  </div>
                </div>
              ))}
            </div>
          </div>
        )}
      </div>

      {/* Organizational Behaviour Patterns */}
      <div className="sub-section" style={{ marginBottom: "22px" }}>
        <div style={{ display: "flex", alignItems: "center", gap: "8px", marginBottom: "12px" }}>
          <BrainIcon size={18} color="#38BDF8" />
          <h3 style={{ margin: 0 }}>Detected Organizational Behaviour Patterns ({patterns.length})</h3>
        </div>
        <div style={{ display: "grid", gridTemplateColumns: "repeat(auto-fit, minmax(280px, 1fr))", gap: "12px" }}>
          {patterns.map((pat, i) => (
            <div
              key={i}
              style={{
                padding: "14px",
                borderRadius: "12px",
                background: "var(--card-bg)",
                border: "1px solid var(--border-color)",
              }}
            >
              <div style={{ display: "flex", justifyContent: "space-between", alignItems: "center", marginBottom: "6px" }}>
                <strong style={{ fontSize: "14px" }}>{pat.title}</strong>
                <span style={{ fontSize: "11px", padding: "2px 8px", borderRadius: "999px", background: "rgba(139,92,246,0.2)", color: "#DDD6FE" }}>
                  {pat.occurrences}x observed
                </span>
              </div>
              <div style={{ fontSize: "12px", opacity: 0.85, marginBottom: "8px", lineHeight: 1.45 }}>{pat.interpretation}</div>
              <div style={{ display: "flex", gap: "10px", fontSize: "12px", opacity: 0.9 }}>
                <span>Success: <strong>{pat.success_rate_percent}%</strong></span>
                <span>Avg Rev: <strong>{pat.avg_revenue_delta_percent >= 0 ? `+${pat.avg_revenue_delta_percent}%` : `${pat.avg_revenue_delta_percent}%`}</strong></span>
                <span>Avg Ret: <strong>{pat.avg_retention_delta_pts >= 0 ? `+${pat.avg_retention_delta_pts}` : pat.avg_retention_delta_pts} pts</strong></span>
              </div>
            </div>
          ))}
        </div>
      </div>

      {/* Strategy Archive Table */}
      <div className="sub-section">
        <div style={{ display: "flex", justifyContent: "space-between", alignItems: "center", flexWrap: "wrap", gap: "10px", marginBottom: "12px" }}>
          <h3 style={{ margin: 0 }}>Complete Strategy Archive ({filteredRecords.length})</h3>
          <div style={{ display: "flex", gap: "8px" }}>
            {["ALL", "SUCCESS", "UNSUCCESSFUL"].map((st) => (
              <button
                key={st}
                type="button"
                onClick={() => setFilterStatus(st)}
                className={filterStatus === st ? "btn-primary" : "btn-secondary"}
                style={{ padding: "6px 12px", fontSize: "12px" }}
              >
                {st}
              </button>
            ))}
          </div>
        </div>

        {loading ? (
          <p className="empty-text">Loading historical decision memory...</p>
        ) : (
          <div style={{ overflowX: "auto" }}>
            <table className="data-table">
              <thead>
                <tr>
                  <th>Strategy</th>
                  <th>Type</th>
                  <th>Status</th>
                  <th>Behaviour Pattern</th>
                  <th>Rev Δ%</th>
                  <th>Margin Δ</th>
                  <th>Retention Δ</th>
                  <th>Lesson Learned</th>
                </tr>
              </thead>
              <tbody>
                {filteredRecords.map((r) => (
                  <tr key={r.id}>
                    <td><strong>{r.strategy_title}</strong></td>
                    <td>{r.scenario_type}</td>
                    <td>
                      <span style={{ color: r.outcome_status === "SUCCESS" ? "#34D399" : "#F87171", fontWeight: 700 }}>
                        {r.outcome_status}
                      </span>
                    </td>
                    <td>{r.behaviour_pattern}</td>
                    <td>{r.revenue_delta_percent >= 0 ? `+${r.revenue_delta_percent}%` : `${r.revenue_delta_percent}%`}</td>
                    <td>{r.margin_delta_pts >= 0 ? `+${r.margin_delta_pts}` : r.margin_delta_pts} pts</td>
                    <td>{r.retention_delta_pts >= 0 ? `+${r.retention_delta_pts}` : r.retention_delta_pts} pts</td>
                    <td style={{ maxWidth: "340px" }}>{r.lesson_learned}</td>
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
