package com.twiniq.entity;

import jakarta.persistence.*;

@Entity
@Table(name = "currencies")
public class Currency {

    @Id
    @Column(length = 10)
    private String code;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(nullable = false, length = 16)
    private String symbol;

    @Column(name = "decimal_places", nullable = false)
    private Integer decimalPlaces = 2;

    @Column(name = "locale_tag", nullable = false, length = 30)
    private String localeTag = "en-US";

    @Column(name = "country_or_region", length = 100)
    private String countryOrRegion;

    @Column(name = "is_active", nullable = false)
    private Boolean isActive = true;

    public Currency() {}

    public Currency(String code, String name, String symbol, int decimalPlaces, String localeTag, String countryOrRegion) {
        this.code = code;
        this.name = name;
        this.symbol = symbol;
        this.decimalPlaces = decimalPlaces;
        this.localeTag = localeTag;
        this.countryOrRegion = countryOrRegion;
        this.isActive = true;
    }

    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getSymbol() { return symbol; }
    public void setSymbol(String symbol) { this.symbol = symbol; }
    public Integer getDecimalPlaces() { return decimalPlaces; }
    public void setDecimalPlaces(Integer decimalPlaces) { this.decimalPlaces = decimalPlaces; }
    public String getLocaleTag() { return localeTag; }
    public void setLocaleTag(String localeTag) { this.localeTag = localeTag; }
    public String getCountryOrRegion() { return countryOrRegion; }
    public void setCountryOrRegion(String countryOrRegion) { this.countryOrRegion = countryOrRegion; }
    public Boolean getIsActive() { return isActive; }
    public void setIsActive(Boolean isActive) { this.isActive = isActive; }
}
