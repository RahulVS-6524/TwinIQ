package com.twiniq.entity;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "international_transactions")
public class InternationalTransaction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "business_id", nullable = false)
    private Business business;

    @Column(name = "transaction_reference", nullable = false, length = 100)
    private String transactionReference;

    @Column(nullable = false, length = 100)
    private String country;

    @Column(name = "market_region", nullable = false, length = 30)
    private String marketRegion; // DOMESTIC, INTERNATIONAL

    @Column(name = "transaction_type", nullable = false, length = 50)
    private String transactionType; // REVENUE, EXPENSE, SUPPLIER_PAYMENT, CUSTOMER_RECEIVABLE, OPERATING_COST

    @Column(name = "original_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal originalAmount;

    @Column(name = "original_currency", nullable = false, length = 10)
    private String originalCurrency;

    @Column(name = "settlement_amount", precision = 19, scale = 4)
    private BigDecimal settlementAmount;

    @Column(name = "settlement_currency", nullable = false, length = 10)
    private String settlementCurrency;

    @Column(name = "converted_reporting_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal convertedReportingAmount;

    @Column(name = "reporting_currency", nullable = false, length = 10)
    private String reportingCurrency;

    @Column(name = "exchange_rate", nullable = false, precision = 19, scale = 8)
    private BigDecimal exchangeRate;

    @Column(name = "exchange_rate_date", nullable = false)
    private LocalDate exchangeRateDate;

    @Column(name = "exchange_rate_provider", nullable = false, length = 80)
    private String exchangeRateProvider;

    @Column(name = "settlement_exchange_rate", precision = 19, scale = 8)
    private BigDecimal settlementExchangeRate;

    @Column(name = "realized_fx_gain_loss", precision = 19, scale = 4)
    private BigDecimal realizedFxGainLoss = BigDecimal.ZERO;

    @Column(name = "unrealized_fx_gain_loss", precision = 19, scale = 4)
    private BigDecimal unrealizedFxGainLoss = BigDecimal.ZERO;

    @Column(name = "is_settled", nullable = false)
    private Boolean isSettled = false;

    @Column(name = "transaction_date", nullable = false)
    private LocalDate transactionDate;

    @Column(columnDefinition = "TEXT")
    private String notes;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) createdAt = LocalDateTime.now();
    }

    public InternationalTransaction() {}

    public Long getId() { return id; }
    public Business getBusiness() { return business; }
    public void setBusiness(Business business) { this.business = business; }
    public String getTransactionReference() { return transactionReference; }
    public void setTransactionReference(String transactionReference) { this.transactionReference = transactionReference; }
    public String getCountry() { return country; }
    public void setCountry(String country) { this.country = country; }
    public String getMarketRegion() { return marketRegion; }
    public void setMarketRegion(String marketRegion) { this.marketRegion = marketRegion; }
    public String getTransactionType() { return transactionType; }
    public void setTransactionType(String transactionType) { this.transactionType = transactionType; }
    public BigDecimal getOriginalAmount() { return originalAmount; }
    public void setOriginalAmount(BigDecimal originalAmount) { this.originalAmount = originalAmount; }
    public String getOriginalCurrency() { return originalCurrency; }
    public void setOriginalCurrency(String originalCurrency) { this.originalCurrency = originalCurrency; }
    public BigDecimal getSettlementAmount() { return settlementAmount; }
    public void setSettlementAmount(BigDecimal settlementAmount) { this.settlementAmount = settlementAmount; }
    public String getSettlementCurrency() { return settlementCurrency; }
    public void setSettlementCurrency(String settlementCurrency) { this.settlementCurrency = settlementCurrency; }
    public BigDecimal getConvertedReportingAmount() { return convertedReportingAmount; }
    public void setConvertedReportingAmount(BigDecimal convertedReportingAmount) { this.convertedReportingAmount = convertedReportingAmount; }
    public String getReportingCurrency() { return reportingCurrency; }
    public void setReportingCurrency(String reportingCurrency) { this.reportingCurrency = reportingCurrency; }
    public BigDecimal getExchangeRate() { return exchangeRate; }
    public void setExchangeRate(BigDecimal exchangeRate) { this.exchangeRate = exchangeRate; }
    public LocalDate getExchangeRateDate() { return exchangeRateDate; }
    public void setExchangeRateDate(LocalDate exchangeRateDate) { this.exchangeRateDate = exchangeRateDate; }
    public String getExchangeRateProvider() { return exchangeRateProvider; }
    public void setExchangeRateProvider(String exchangeRateProvider) { this.exchangeRateProvider = exchangeRateProvider; }
    public BigDecimal getSettlementExchangeRate() { return settlementExchangeRate; }
    public void setSettlementExchangeRate(BigDecimal settlementExchangeRate) { this.settlementExchangeRate = settlementExchangeRate; }
    public BigDecimal getRealizedFxGainLoss() { return realizedFxGainLoss; }
    public void setRealizedFxGainLoss(BigDecimal realizedFxGainLoss) { this.realizedFxGainLoss = realizedFxGainLoss; }
    public BigDecimal getUnrealizedFxGainLoss() { return unrealizedFxGainLoss; }
    public void setUnrealizedFxGainLoss(BigDecimal unrealizedFxGainLoss) { this.unrealizedFxGainLoss = unrealizedFxGainLoss; }
    public Boolean getIsSettled() { return isSettled; }
    public void setIsSettled(Boolean isSettled) { this.isSettled = isSettled; }
    public LocalDate getTransactionDate() { return transactionDate; }
    public void setTransactionDate(LocalDate transactionDate) { this.transactionDate = transactionDate; }
    public String getNotes() { return notes; }
    public void setNotes(String notes) { this.notes = notes; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
