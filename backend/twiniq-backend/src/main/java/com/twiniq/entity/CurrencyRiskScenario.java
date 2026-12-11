package com.twiniq.entity;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "currency_risk_scenarios")
public class CurrencyRiskScenario {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "business_id", nullable = false)
    private Business business;

    @Column(name = "scenario_name", nullable = false, length = 200)
    private String scenarioName;

    @Column(name = "base_currency", nullable = false, length = 10)
    private String baseCurrency;

    @Column(name = "quote_currency", nullable = false, length = 10)
    private String quoteCurrency;

    @Column(name = "shock_percent", nullable = false, precision = 8, scale = 2)
    private BigDecimal shockPercent;

    @Column(name = "revenue_exposure_share_percent", nullable = false, precision = 6, scale = 2)
    private BigDecimal revenueExposureSharePercent = BigDecimal.ZERO;

    @Column(name = "supplier_cost_exposure_share_percent", nullable = false, precision = 6, scale = 2)
    private BigDecimal supplierCostExposureSharePercent = BigDecimal.ZERO;

    @Column(name = "receivables_exposure_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal receivablesExposureAmount = BigDecimal.ZERO;

    @Column(name = "payables_exposure_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal payablesExposureAmount = BigDecimal.ZERO;

    @Column(name = "estimated_revenue_impact", nullable = false, precision = 19, scale = 4)
    private BigDecimal estimatedRevenueImpact = BigDecimal.ZERO;

    @Column(name = "estimated_profit_impact", nullable = false, precision = 19, scale = 4)
    private BigDecimal estimatedProfitImpact = BigDecimal.ZERO;

    @Column(name = "estimated_cash_flow_impact", nullable = false, precision = 19, scale = 4)
    private BigDecimal estimatedCashFlowImpact = BigDecimal.ZERO;

    @Column(name = "unrealized_fx_impact", nullable = false, precision = 19, scale = 4)
    private BigDecimal unrealizedFxImpact = BigDecimal.ZERO;

    @Column(name = "realized_fx_impact", nullable = false, precision = 19, scale = 4)
    private BigDecimal realizedFxImpact = BigDecimal.ZERO;

    @Column(name = "reporting_currency", nullable = false, length = 10)
    private String reportingCurrency;

    @Column(columnDefinition = "TEXT")
    private String explanation;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) createdAt = LocalDateTime.now();
    }

    public CurrencyRiskScenario() {}

    public Long getId() { return id; }
    public Business getBusiness() { return business; }
    public void setBusiness(Business business) { this.business = business; }
    public String getScenarioName() { return scenarioName; }
    public void setScenarioName(String scenarioName) { this.scenarioName = scenarioName; }
    public String getBaseCurrency() { return baseCurrency; }
    public void setBaseCurrency(String baseCurrency) { this.baseCurrency = baseCurrency; }
    public String getQuoteCurrency() { return quoteCurrency; }
    public void setQuoteCurrency(String quoteCurrency) { this.quoteCurrency = quoteCurrency; }
    public BigDecimal getShockPercent() { return shockPercent; }
    public void setShockPercent(BigDecimal shockPercent) { this.shockPercent = shockPercent; }
    public BigDecimal getRevenueExposureSharePercent() { return revenueExposureSharePercent; }
    public void setRevenueExposureSharePercent(BigDecimal revenueExposureSharePercent) { this.revenueExposureSharePercent = revenueExposureSharePercent; }
    public BigDecimal getSupplierCostExposureSharePercent() { return supplierCostExposureSharePercent; }
    public void setSupplierCostExposureSharePercent(BigDecimal supplierCostExposureSharePercent) { this.supplierCostExposureSharePercent = supplierCostExposureSharePercent; }
    public BigDecimal getReceivablesExposureAmount() { return receivablesExposureAmount; }
    public void setReceivablesExposureAmount(BigDecimal receivablesExposureAmount) { this.receivablesExposureAmount = receivablesExposureAmount; }
    public BigDecimal getPayablesExposureAmount() { return payablesExposureAmount; }
    public void setPayablesExposureAmount(BigDecimal payablesExposureAmount) { this.payablesExposureAmount = payablesExposureAmount; }
    public BigDecimal getEstimatedRevenueImpact() { return estimatedRevenueImpact; }
    public void setEstimatedRevenueImpact(BigDecimal estimatedRevenueImpact) { this.estimatedRevenueImpact = estimatedRevenueImpact; }
    public BigDecimal getEstimatedProfitImpact() { return estimatedProfitImpact; }
    public void setEstimatedProfitImpact(BigDecimal estimatedProfitImpact) { this.estimatedProfitImpact = estimatedProfitImpact; }
    public BigDecimal getEstimatedCashFlowImpact() { return estimatedCashFlowImpact; }
    public void setEstimatedCashFlowImpact(BigDecimal estimatedCashFlowImpact) { this.estimatedCashFlowImpact = estimatedCashFlowImpact; }
    public BigDecimal getUnrealizedFxImpact() { return unrealizedFxImpact; }
    public void setUnrealizedFxImpact(BigDecimal unrealizedFxImpact) { this.unrealizedFxImpact = unrealizedFxImpact; }
    public BigDecimal getRealizedFxImpact() { return realizedFxImpact; }
    public void setRealizedFxImpact(BigDecimal realizedFxImpact) { this.realizedFxImpact = realizedFxImpact; }
    public String getReportingCurrency() { return reportingCurrency; }
    public void setReportingCurrency(String reportingCurrency) { this.reportingCurrency = reportingCurrency; }
    public String getExplanation() { return explanation; }
    public void setExplanation(String explanation) { this.explanation = explanation; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
