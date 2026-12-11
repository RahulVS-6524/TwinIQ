package com.twiniq.entity;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "foreign_exchange_exposures")
public class ForeignExchangeExposure {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "business_id", nullable = false)
    private Business business;

    @Column(name = "exposure_type", nullable = false, length = 50)
    private String exposureType; // RECEIVABLE, PAYABLE, SUPPLIER_CONTRACT, CASH_RESERVE

    @Column(name = "counterparty_country", nullable = false, length = 100)
    private String counterpartyCountry;

    @Column(name = "exposure_currency", nullable = false, length = 10)
    private String exposureCurrency;

    @Column(name = "reporting_currency", nullable = false, length = 10)
    private String reportingCurrency;

    @Column(name = "notional_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal notionalAmount;

    @Column(name = "booked_rate", nullable = false, precision = 19, scale = 8)
    private BigDecimal bookedRate;

    @Column(name = "current_rate", nullable = false, precision = 19, scale = 8)
    private BigDecimal currentRate;

    @Column(name = "settlement_status", nullable = false, length = 30)
    private String settlementStatus; // UNREALIZED, REALIZED

    @Column(name = "unrealized_gain_loss", nullable = false, precision = 19, scale = 4)
    private BigDecimal unrealizedGainLoss = BigDecimal.ZERO;

    @Column(name = "realized_gain_loss", nullable = false, precision = 19, scale = 4)
    private BigDecimal realizedGainLoss = BigDecimal.ZERO;

    @Column(name = "hedge_ratio_percent", nullable = false, precision = 6, scale = 2)
    private BigDecimal hedgeRatioPercent = BigDecimal.ZERO;

    @Column(name = "maturity_date")
    private LocalDate maturityDate;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    @PreUpdate
    protected void onSave() {
        updatedAt = LocalDateTime.now();
    }

    public ForeignExchangeExposure() {}

    public Long getId() { return id; }
    public Business getBusiness() { return business; }
    public void setBusiness(Business business) { this.business = business; }
    public String getExposureType() { return exposureType; }
    public void setExposureType(String exposureType) { this.exposureType = exposureType; }
    public String getCounterpartyCountry() { return counterpartyCountry; }
    public void setCounterpartyCountry(String counterpartyCountry) { this.counterpartyCountry = counterpartyCountry; }
    public String getExposureCurrency() { return exposureCurrency; }
    public void setExposureCurrency(String exposureCurrency) { this.exposureCurrency = exposureCurrency; }
    public String getReportingCurrency() { return reportingCurrency; }
    public void setReportingCurrency(String reportingCurrency) { this.reportingCurrency = reportingCurrency; }
    public BigDecimal getNotionalAmount() { return notionalAmount; }
    public void setNotionalAmount(BigDecimal notionalAmount) { this.notionalAmount = notionalAmount; }
    public BigDecimal getBookedRate() { return bookedRate; }
    public void setBookedRate(BigDecimal bookedRate) { this.bookedRate = bookedRate; }
    public BigDecimal getCurrentRate() { return currentRate; }
    public void setCurrentRate(BigDecimal currentRate) { this.currentRate = currentRate; }
    public String getSettlementStatus() { return settlementStatus; }
    public void setSettlementStatus(String settlementStatus) { this.settlementStatus = settlementStatus; }
    public BigDecimal getUnrealizedGainLoss() { return unrealizedGainLoss; }
    public void setUnrealizedGainLoss(BigDecimal unrealizedGainLoss) { this.unrealizedGainLoss = unrealizedGainLoss; }
    public BigDecimal getRealizedGainLoss() { return realizedGainLoss; }
    public void setRealizedGainLoss(BigDecimal realizedGainLoss) { this.realizedGainLoss = realizedGainLoss; }
    public BigDecimal getHedgeRatioPercent() { return hedgeRatioPercent; }
    public void setHedgeRatioPercent(BigDecimal hedgeRatioPercent) { this.hedgeRatioPercent = hedgeRatioPercent; }
    public LocalDate getMaturityDate() { return maturityDate; }
    public void setMaturityDate(LocalDate maturityDate) { this.maturityDate = maturityDate; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
}
