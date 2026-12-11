package com.twiniq.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "businesses")
public class Business {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String businessCode;

    @Column(nullable = false)
    private String businessName;

    private String industry;

    private String description;

    private String location;

    private String contactEmail;

    private String contactPhone;

    @Column(name = "country", length = 100)
    private String country = "India";

    @Column(name = "primary_operating_currency", length = 10)
    private String primaryOperatingCurrency = "INR";

    @Column(name = "reporting_currency", length = 10)
    private String reportingCurrency = "INR";

    @Column(name = "supported_currencies", length = 500)
    private String supportedCurrencies = "INR,USD,EUR,GBP,AED,CAD,AUD,SGD,JPY,SAR";

    @Column(name = "accounting_policy", length = 80)
    private String accountingPolicy = "MANAGEMENT_REPORTING_IFRS_ALIGNED";

    @Column(name = "fx_translation_method", length = 80)
    private String fxTranslationMethod = "SPOT_AND_CLOSING_RATE";

    @Column(name = "currency_display_locale", length = 30)
    private String currencyDisplayLocale = "en-IN";

    @Column(nullable = false)
    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
        updatedAt = LocalDateTime.now();
        if (country == null || country.isBlank()) country = "India";
        if (primaryOperatingCurrency == null || primaryOperatingCurrency.isBlank()) primaryOperatingCurrency = "INR";
        if (reportingCurrency == null || reportingCurrency.isBlank()) reportingCurrency = primaryOperatingCurrency;
        if (supportedCurrencies == null || supportedCurrencies.isBlank()) supportedCurrencies = "INR,USD,EUR,GBP,AED,CAD,AUD,SGD,JPY,SAR";
        if (accountingPolicy == null || accountingPolicy.isBlank()) accountingPolicy = "MANAGEMENT_REPORTING_IFRS_ALIGNED";
        if (fxTranslationMethod == null || fxTranslationMethod.isBlank()) fxTranslationMethod = "SPOT_AND_CLOSING_RATE";
        if (currencyDisplayLocale == null || currencyDisplayLocale.isBlank()) currencyDisplayLocale = "en-IN";
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }

    public Business() {
    }

    public Long getId() {
        return id;
    }

    public String getBusinessCode() {
        return businessCode;
    }

    public void setBusinessCode(String businessCode) {
        this.businessCode = businessCode;
    }

    public String getBusinessName() {
        return businessName;
    }

    public void setBusinessName(String businessName) {
        this.businessName = businessName;
    }

    public String getIndustry() {
        return industry;
    }

    public void setIndustry(String industry) {
        this.industry = industry;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getLocation() {
        return location;
    }

    public void setLocation(String location) {
        this.location = location;
    }

    public String getContactEmail() {
        return contactEmail;
    }

    public void setContactEmail(String contactEmail) {
        this.contactEmail = contactEmail;
    }

    public String getContactPhone() {
        return contactPhone;
    }

    public void setContactPhone(String contactPhone) {
        this.contactPhone = contactPhone;
    }

    public String getCountry() { return country; }
    public void setCountry(String country) { this.country = country; }
    public String getPrimaryOperatingCurrency() { return primaryOperatingCurrency; }
    public void setPrimaryOperatingCurrency(String primaryOperatingCurrency) { this.primaryOperatingCurrency = primaryOperatingCurrency; }
    public String getReportingCurrency() { return reportingCurrency; }
    public void setReportingCurrency(String reportingCurrency) { this.reportingCurrency = reportingCurrency; }
    public String getSupportedCurrencies() { return supportedCurrencies; }
    public void setSupportedCurrencies(String supportedCurrencies) { this.supportedCurrencies = supportedCurrencies; }
    public String getAccountingPolicy() { return accountingPolicy; }
    public void setAccountingPolicy(String accountingPolicy) { this.accountingPolicy = accountingPolicy; }
    public String getFxTranslationMethod() { return fxTranslationMethod; }
    public void setFxTranslationMethod(String fxTranslationMethod) { this.fxTranslationMethod = fxTranslationMethod; }
    public String getCurrencyDisplayLocale() { return currencyDisplayLocale; }
    public void setCurrencyDisplayLocale(String currencyDisplayLocale) { this.currencyDisplayLocale = currencyDisplayLocale; }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }
}