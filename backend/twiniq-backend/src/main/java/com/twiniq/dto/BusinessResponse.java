package com.twiniq.dto;

import com.twiniq.entity.Business;

import java.time.LocalDateTime;

public class BusinessResponse {

    private Long id;
    private String businessCode;
    private String businessName;
    private String industry;
    private String description;
    private String location;
    private String contactEmail;
    private String contactPhone;
    private String country;
    private String primaryOperatingCurrency;
    private String reportingCurrency;
    private String supportedCurrencies;
    private String accountingPolicy;
    private String fxTranslationMethod;
    private String currencyDisplayLocale;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public BusinessResponse() {
    }

    public static BusinessResponse fromEntity(Business business) {

        BusinessResponse response = new BusinessResponse();

        response.id = business.getId();
        response.businessCode = business.getBusinessCode();
        response.businessName = business.getBusinessName();
        response.industry = business.getIndustry();
        response.description = business.getDescription();
        response.location = business.getLocation();
        response.contactEmail = business.getContactEmail();
        response.contactPhone = business.getContactPhone();
        response.country = business.getCountry() != null ? business.getCountry() : "India";
        response.primaryOperatingCurrency = business.getPrimaryOperatingCurrency() != null ? business.getPrimaryOperatingCurrency() : "INR";
        response.reportingCurrency = business.getReportingCurrency() != null ? business.getReportingCurrency() : response.primaryOperatingCurrency;
        response.supportedCurrencies = business.getSupportedCurrencies() != null ? business.getSupportedCurrencies() : "INR,USD,EUR,GBP,AED,CAD,AUD,SGD,JPY,SAR";
        response.accountingPolicy = business.getAccountingPolicy() != null ? business.getAccountingPolicy() : "MANAGEMENT_REPORTING_IFRS_ALIGNED";
        response.fxTranslationMethod = business.getFxTranslationMethod() != null ? business.getFxTranslationMethod() : "SPOT_AND_CLOSING_RATE";
        response.currencyDisplayLocale = business.getCurrencyDisplayLocale() != null ? business.getCurrencyDisplayLocale() : "en-IN";
        response.createdAt = business.getCreatedAt();
        response.updatedAt = business.getUpdatedAt();

        return response;
    }

    public Long getId() {
        return id;
    }

    public String getBusinessCode() {
        return businessCode;
    }

    public String getBusinessName() {
        return businessName;
    }

    public String getIndustry() {
        return industry;
    }

    public String getDescription() {
        return description;
    }

    public String getLocation() {
        return location;
    }

    public String getContactEmail() {
        return contactEmail;
    }

    public String getContactPhone() {
        return contactPhone;
    }

    public String getCountry() { return country; }
    public String getPrimaryOperatingCurrency() { return primaryOperatingCurrency; }
    public String getReportingCurrency() { return reportingCurrency; }
    public String getSupportedCurrencies() { return supportedCurrencies; }
    public String getAccountingPolicy() { return accountingPolicy; }
    public String getFxTranslationMethod() { return fxTranslationMethod; }
    public String getCurrencyDisplayLocale() { return currencyDisplayLocale; }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }
}