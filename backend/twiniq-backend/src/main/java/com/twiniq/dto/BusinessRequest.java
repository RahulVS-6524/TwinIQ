package com.twiniq.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public class BusinessRequest {

    @NotBlank(message = "Business code is required")
    @Size(max = 50, message = "Business code must not exceed 50 characters")
    private String businessCode;

    @NotBlank(message = "Business name is required")
    @Size(max = 150, message = "Business name must not exceed 150 characters")
    private String businessName;

    @Size(max = 100, message = "Industry must not exceed 100 characters")
    private String industry;

    @Size(max = 500, message = "Description must not exceed 500 characters")
    private String description;

    @Size(max = 150, message = "Location must not exceed 150 characters")
    private String location;

    @Email(message = "Invalid email format")
    private String contactEmail;

    @Size(max = 20, message = "Phone number must not exceed 20 characters")
    private String contactPhone;

    private String country;
    private String primaryOperatingCurrency;
    private String reportingCurrency;
    private String supportedCurrencies;
    private String accountingPolicy;
    private String fxTranslationMethod;
    private String currencyDisplayLocale;

    public BusinessRequest() {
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
}