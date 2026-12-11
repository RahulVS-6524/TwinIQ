package com.twiniq.entity;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "global_revenue_targets")
public class GlobalRevenueTarget {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "business_id", nullable = false)
    private Business business;

    @Column(nullable = false, length = 100)
    private String country;

    @Column(name = "period_type", nullable = false, length = 30)
    private String periodType; // MONTHLY, QUARTERLY, ANNUAL

    @Column(name = "period_label", nullable = false, length = 50)
    private String periodLabel;

    @Column(name = "target_currency", nullable = false, length = 10)
    private String targetCurrency;

    @Column(name = "target_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal targetAmount;

    @Column(name = "actual_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal actualAmount = BigDecimal.ZERO;

    @Column(name = "reporting_currency", nullable = false, length = 10)
    private String reportingCurrency;

    @Column(name = "consolidated_target_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal consolidatedTargetAmount;

    @Column(name = "consolidated_actual_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal consolidatedActualAmount = BigDecimal.ZERO;

    @Column(name = "achievement_percent", nullable = false, precision = 8, scale = 2)
    private BigDecimal achievementPercent = BigDecimal.ZERO;

    @Column(name = "exchange_rate_used", nullable = false, precision = 19, scale = 8)
    private BigDecimal exchangeRateUsed;

    @Column(name = "exchange_rate_date", nullable = false)
    private LocalDate exchangeRateDate;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) createdAt = LocalDateTime.now();
    }

    public GlobalRevenueTarget() {}

    public Long getId() { return id; }
    public Business getBusiness() { return business; }
    public void setBusiness(Business business) { this.business = business; }
    public String getCountry() { return country; }
    public void setCountry(String country) { this.country = country; }
    public String getPeriodType() { return periodType; }
    public void setPeriodType(String periodType) { this.periodType = periodType; }
    public String getPeriodLabel() { return periodLabel; }
    public void setPeriodLabel(String periodLabel) { this.periodLabel = periodLabel; }
    public String getTargetCurrency() { return targetCurrency; }
    public void setTargetCurrency(String targetCurrency) { this.targetCurrency = targetCurrency; }
    public BigDecimal getTargetAmount() { return targetAmount; }
    public void setTargetAmount(BigDecimal targetAmount) { this.targetAmount = targetAmount; }
    public BigDecimal getActualAmount() { return actualAmount; }
    public void setActualAmount(BigDecimal actualAmount) { this.actualAmount = actualAmount; }
    public String getReportingCurrency() { return reportingCurrency; }
    public void setReportingCurrency(String reportingCurrency) { this.reportingCurrency = reportingCurrency; }
    public BigDecimal getConsolidatedTargetAmount() { return consolidatedTargetAmount; }
    public void setConsolidatedTargetAmount(BigDecimal consolidatedTargetAmount) { this.consolidatedTargetAmount = consolidatedTargetAmount; }
    public BigDecimal getConsolidatedActualAmount() { return consolidatedActualAmount; }
    public void setConsolidatedActualAmount(BigDecimal consolidatedActualAmount) { this.consolidatedActualAmount = consolidatedActualAmount; }
    public BigDecimal getAchievementPercent() { return achievementPercent; }
    public void setAchievementPercent(BigDecimal achievementPercent) { this.achievementPercent = achievementPercent; }
    public BigDecimal getExchangeRateUsed() { return exchangeRateUsed; }
    public void setExchangeRateUsed(BigDecimal exchangeRateUsed) { this.exchangeRateUsed = exchangeRateUsed; }
    public LocalDate getExchangeRateDate() { return exchangeRateDate; }
    public void setExchangeRateDate(LocalDate exchangeRateDate) { this.exchangeRateDate = exchangeRateDate; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
