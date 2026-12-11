package com.twiniq.entity;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "market_revenues")
public class MarketRevenue {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "business_id", nullable = false)
    private Business business;

    @Column(nullable = false, length = 100)
    private String country;

    @Column(name = "market_type", nullable = false, length = 30)
    private String marketType; // DOMESTIC, INTERNATIONAL

    @Column(name = "period_label", nullable = false, length = 50)
    private String periodLabel;

    @Column(name = "currency_code", nullable = false, length = 10)
    private String currencyCode;

    @Column(name = "original_revenue", nullable = false, precision = 19, scale = 4)
    private BigDecimal originalRevenue;

    @Column(name = "original_expenses", nullable = false, precision = 19, scale = 4)
    private BigDecimal originalExpenses = BigDecimal.ZERO;

    @Column(name = "consolidated_revenue", nullable = false, precision = 19, scale = 4)
    private BigDecimal consolidatedRevenue;

    @Column(name = "consolidated_expenses", nullable = false, precision = 19, scale = 4)
    private BigDecimal consolidatedExpenses = BigDecimal.ZERO;

    @Column(name = "reporting_currency", nullable = false, length = 10)
    private String reportingCurrency;

    @Column(name = "exchange_rate", nullable = false, precision = 19, scale = 8)
    private BigDecimal exchangeRate;

    @Column(name = "exchange_rate_date", nullable = false)
    private LocalDate exchangeRateDate;

    @Column(name = "exchange_rate_provider", nullable = false, length = 80)
    private String exchangeRateProvider;

    @Column(name = "customer_count")
    private Integer customerCount = 0;

    @Column(name = "customer_acquisition_cost", precision = 19, scale = 4)
    private BigDecimal customerAcquisitionCost = BigDecimal.ZERO;

    @Column(name = "growth_percent", precision = 8, scale = 2)
    private BigDecimal growthPercent = BigDecimal.ZERO;

    @Column(name = "recorded_at", nullable = false)
    private LocalDateTime recordedAt;

    @PrePersist
    protected void onCreate() {
        if (recordedAt == null) recordedAt = LocalDateTime.now();
    }

    public MarketRevenue() {}

    public Long getId() { return id; }
    public Business getBusiness() { return business; }
    public void setBusiness(Business business) { this.business = business; }
    public String getCountry() { return country; }
    public void setCountry(String country) { this.country = country; }
    public String getMarketType() { return marketType; }
    public void setMarketType(String marketType) { this.marketType = marketType; }
    public String getPeriodLabel() { return periodLabel; }
    public void setPeriodLabel(String periodLabel) { this.periodLabel = periodLabel; }
    public String getCurrencyCode() { return currencyCode; }
    public void setCurrencyCode(String currencyCode) { this.currencyCode = currencyCode; }
    public BigDecimal getOriginalRevenue() { return originalRevenue; }
    public void setOriginalRevenue(BigDecimal originalRevenue) { this.originalRevenue = originalRevenue; }
    public BigDecimal getOriginalExpenses() { return originalExpenses; }
    public void setOriginalExpenses(BigDecimal originalExpenses) { this.originalExpenses = originalExpenses; }
    public BigDecimal getConsolidatedRevenue() { return consolidatedRevenue; }
    public void setConsolidatedRevenue(BigDecimal consolidatedRevenue) { this.consolidatedRevenue = consolidatedRevenue; }
    public BigDecimal getConsolidatedExpenses() { return consolidatedExpenses; }
    public void setConsolidatedExpenses(BigDecimal consolidatedExpenses) { this.consolidatedExpenses = consolidatedExpenses; }
    public String getReportingCurrency() { return reportingCurrency; }
    public void setReportingCurrency(String reportingCurrency) { this.reportingCurrency = reportingCurrency; }
    public BigDecimal getExchangeRate() { return exchangeRate; }
    public void setExchangeRate(BigDecimal exchangeRate) { this.exchangeRate = exchangeRate; }
    public LocalDate getExchangeRateDate() { return exchangeRateDate; }
    public void setExchangeRateDate(LocalDate exchangeRateDate) { this.exchangeRateDate = exchangeRateDate; }
    public String getExchangeRateProvider() { return exchangeRateProvider; }
    public void setExchangeRateProvider(String exchangeRateProvider) { this.exchangeRateProvider = exchangeRateProvider; }
    public Integer getCustomerCount() { return customerCount; }
    public void setCustomerCount(Integer customerCount) { this.customerCount = customerCount; }
    public BigDecimal getCustomerAcquisitionCost() { return customerAcquisitionCost; }
    public void setCustomerAcquisitionCost(BigDecimal customerAcquisitionCost) { this.customerAcquisitionCost = customerAcquisitionCost; }
    public BigDecimal getGrowthPercent() { return growthPercent; }
    public void setGrowthPercent(BigDecimal growthPercent) { this.growthPercent = growthPercent; }
    public LocalDateTime getRecordedAt() { return recordedAt; }
    public void setRecordedAt(LocalDateTime recordedAt) { this.recordedAt = recordedAt; }
}
