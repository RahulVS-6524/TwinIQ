package com.twiniq.entity;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "decision_memory")
public class DecisionMemory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "business_id", nullable = false)
    private Business business;

    @Column(name = "scenario_id")
    private Long scenarioId;

    @Column(name = "simulation_id")
    private Long simulationId;

    @Column(name = "decision_id")
    private Long decisionId;

    @Column(name = "actual_outcome_id")
    private Long actualOutcomeId;

    @Column(name = "strategy_title", nullable = false, length = 200)
    private String strategyTitle;

    @Column(name = "scenario_type", nullable = false, length = 50)
    private String scenarioType;

    // Baseline state context
    @Column(name = "baseline_revenue", precision = 15, scale = 2)
    private BigDecimal baselineRevenue;

    @Column(name = "baseline_profit_margin", precision = 6, scale = 2)
    private BigDecimal baselineProfitMargin;

    @Column(name = "baseline_customer_retention", precision = 6, scale = 2)
    private BigDecimal baselineCustomerRetention;

    @Column(name = "baseline_cac", precision = 12, scale = 2)
    private BigDecimal baselineCac;

    @Column(name = "baseline_efficiency", precision = 6, scale = 2)
    private BigDecimal baselineEfficiency;

    @Column(name = "baseline_risk", precision = 6, scale = 2)
    private BigDecimal baselineRisk;

    // Strategic levers applied
    @Column(name = "price_change_percent", precision = 6, scale = 2)
    private BigDecimal priceChangePercent = BigDecimal.ZERO;

    @Column(name = "marketing_spend_change_percent", precision = 6, scale = 2)
    private BigDecimal marketingSpendChangePercent = BigDecimal.ZERO;

    @Column(name = "supplier_cost_change_percent", precision = 6, scale = 2)
    private BigDecimal supplierCostChangePercent = BigDecimal.ZERO;

    @Column(name = "demand_change_percent", precision = 6, scale = 2)
    private BigDecimal demandChangePercent = BigDecimal.ZERO;

    // Realized outcomes & deltas
    @Column(name = "actual_revenue", precision = 15, scale = 2)
    private BigDecimal actualRevenue;

    @Column(name = "actual_profit_margin", precision = 6, scale = 2)
    private BigDecimal actualProfitMargin;

    @Column(name = "actual_customer_retention", precision = 6, scale = 2)
    private BigDecimal actualCustomerRetention;

    @Column(name = "revenue_delta_percent", precision = 8, scale = 2)
    private BigDecimal revenueDeltaPercent = BigDecimal.ZERO;

    @Column(name = "margin_delta_pts", precision = 6, scale = 2)
    private BigDecimal marginDeltaPts = BigDecimal.ZERO;

    @Column(name = "retention_delta_pts", precision = 6, scale = 2)
    private BigDecimal retentionDeltaPts = BigDecimal.ZERO;

    @Column(name = "cac_delta_percent", precision = 8, scale = 2)
    private BigDecimal cacDeltaPercent = BigDecimal.ZERO;

    @Column(name = "outcome_status", nullable = false, length = 30)
    private String outcomeStatus; // SUCCESS, PARTIAL_SUCCESS, UNSUCCESSFUL

    @Column(name = "behaviour_pattern", length = 120)
    private String behaviourPattern;

    @Column(name = "lesson_learned", columnDefinition = "TEXT")
    private String lessonLearned;

    @Column(name = "recommended_adjustment", columnDefinition = "TEXT")
    private String recommendedAdjustment;

    @Column(name = "recorded_at", nullable = false)
    private LocalDateTime recordedAt;

    @PrePersist
    protected void onCreate() {
        if (recordedAt == null) {
            recordedAt = LocalDateTime.now();
        }
    }

    public DecisionMemory() {
    }

    public Long getId() { return id; }
    public Business getBusiness() { return business; }
    public void setBusiness(Business business) { this.business = business; }
    public Long getScenarioId() { return scenarioId; }
    public void setScenarioId(Long scenarioId) { this.scenarioId = scenarioId; }
    public Long getSimulationId() { return simulationId; }
    public void setSimulationId(Long simulationId) { this.simulationId = simulationId; }
    public Long getDecisionId() { return decisionId; }
    public void setDecisionId(Long decisionId) { this.decisionId = decisionId; }
    public Long getActualOutcomeId() { return actualOutcomeId; }
    public void setActualOutcomeId(Long actualOutcomeId) { this.actualOutcomeId = actualOutcomeId; }
    public String getStrategyTitle() { return strategyTitle; }
    public void setStrategyTitle(String strategyTitle) { this.strategyTitle = strategyTitle; }
    public String getScenarioType() { return scenarioType; }
    public void setScenarioType(String scenarioType) { this.scenarioType = scenarioType; }
    public BigDecimal getBaselineRevenue() { return baselineRevenue; }
    public void setBaselineRevenue(BigDecimal baselineRevenue) { this.baselineRevenue = baselineRevenue; }
    public BigDecimal getBaselineProfitMargin() { return baselineProfitMargin; }
    public void setBaselineProfitMargin(BigDecimal baselineProfitMargin) { this.baselineProfitMargin = baselineProfitMargin; }
    public BigDecimal getBaselineCustomerRetention() { return baselineCustomerRetention; }
    public void setBaselineCustomerRetention(BigDecimal baselineCustomerRetention) { this.baselineCustomerRetention = baselineCustomerRetention; }
    public BigDecimal getBaselineCac() { return baselineCac; }
    public void setBaselineCac(BigDecimal baselineCac) { this.baselineCac = baselineCac; }
    public BigDecimal getBaselineEfficiency() { return baselineEfficiency; }
    public void setBaselineEfficiency(BigDecimal baselineEfficiency) { this.baselineEfficiency = baselineEfficiency; }
    public BigDecimal getBaselineRisk() { return baselineRisk; }
    public void setBaselineRisk(BigDecimal baselineRisk) { this.baselineRisk = baselineRisk; }
    public BigDecimal getPriceChangePercent() { return priceChangePercent; }
    public void setPriceChangePercent(BigDecimal priceChangePercent) { this.priceChangePercent = priceChangePercent; }
    public BigDecimal getMarketingSpendChangePercent() { return marketingSpendChangePercent; }
    public void setMarketingSpendChangePercent(BigDecimal marketingSpendChangePercent) { this.marketingSpendChangePercent = marketingSpendChangePercent; }
    public BigDecimal getSupplierCostChangePercent() { return supplierCostChangePercent; }
    public void setSupplierCostChangePercent(BigDecimal supplierCostChangePercent) { this.supplierCostChangePercent = supplierCostChangePercent; }
    public BigDecimal getDemandChangePercent() { return demandChangePercent; }
    public void setDemandChangePercent(BigDecimal demandChangePercent) { this.demandChangePercent = demandChangePercent; }
    public BigDecimal getActualRevenue() { return actualRevenue; }
    public void setActualRevenue(BigDecimal actualRevenue) { this.actualRevenue = actualRevenue; }
    public BigDecimal getActualProfitMargin() { return actualProfitMargin; }
    public void setActualProfitMargin(BigDecimal actualProfitMargin) { this.actualProfitMargin = actualProfitMargin; }
    public BigDecimal getActualCustomerRetention() { return actualCustomerRetention; }
    public void setActualCustomerRetention(BigDecimal actualCustomerRetention) { this.actualCustomerRetention = actualCustomerRetention; }
    public BigDecimal getRevenueDeltaPercent() { return revenueDeltaPercent; }
    public void setRevenueDeltaPercent(BigDecimal revenueDeltaPercent) { this.revenueDeltaPercent = revenueDeltaPercent; }
    public BigDecimal getMarginDeltaPts() { return marginDeltaPts; }
    public void setMarginDeltaPts(BigDecimal marginDeltaPts) { this.marginDeltaPts = marginDeltaPts; }
    public BigDecimal getRetentionDeltaPts() { return retentionDeltaPts; }
    public void setRetentionDeltaPts(BigDecimal retentionDeltaPts) { this.retentionDeltaPts = retentionDeltaPts; }
    public BigDecimal getCacDeltaPercent() { return cacDeltaPercent; }
    public void setCacDeltaPercent(BigDecimal cacDeltaPercent) { this.cacDeltaPercent = cacDeltaPercent; }
    public String getOutcomeStatus() { return outcomeStatus; }
    public void setOutcomeStatus(String outcomeStatus) { this.outcomeStatus = outcomeStatus; }
    public String getBehaviourPattern() { return behaviourPattern; }
    public void setBehaviourPattern(String behaviourPattern) { this.behaviourPattern = behaviourPattern; }
    public String getLessonLearned() { return lessonLearned; }
    public void setLessonLearned(String lessonLearned) { this.lessonLearned = lessonLearned; }
    public String getRecommendedAdjustment() { return recommendedAdjustment; }
    public void setRecommendedAdjustment(String recommendedAdjustment) { this.recommendedAdjustment = recommendedAdjustment; }
    public LocalDateTime getRecordedAt() { return recordedAt; }
    public void setRecordedAt(LocalDateTime recordedAt) { this.recordedAt = recordedAt; }
}
