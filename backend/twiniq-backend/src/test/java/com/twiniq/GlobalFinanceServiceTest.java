package com.twiniq;

import com.twiniq.dto.LoginRequest;
import com.twiniq.dto.LoginResponse;
import com.twiniq.entity.Business;
import com.twiniq.entity.Currency;
import com.twiniq.entity.ExchangeRate;
import com.twiniq.exception.FxRateUnavailableException;
import com.twiniq.repository.BusinessRepository;
import com.twiniq.repository.ExchangeRateRepository;
import com.twiniq.service.CurrencyFormatUtil;
import com.twiniq.service.ExchangeRateService;
import com.twiniq.service.GlobalFinanceService;
import com.twiniq.service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@Transactional
class GlobalFinanceServiceTest {

    @Autowired
    private ExchangeRateService exchangeRateService;

    @Autowired
    private GlobalFinanceService globalFinanceService;

    @Autowired
    private BusinessRepository businessRepository;

    @Autowired
    private ExchangeRateRepository exchangeRateRepository;

    @Autowired
    private UserService userService;

    @Autowired
    private WebApplicationContext context;

    private MockMvc mockMvc;
    private Business testBusiness;
    private final LocalDate histDate = LocalDate.of(2025, 6, 15);
    private final LocalDate today = LocalDate.now();

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).build();

        testBusiness = new Business();
        testBusiness.setBusinessName("Global Test Corp");
        testBusiness.setBusinessCode("GTC-" + System.nanoTime());
        testBusiness.setIndustry("SaaS");
        testBusiness.setCountry("India");
        testBusiness.setPrimaryOperatingCurrency("INR");
        testBusiness.setReportingCurrency("INR");
        testBusiness.setSupportedCurrencies("INR,USD,EUR,GBP,AED,JPY");
        testBusiness = businessRepository.save(testBusiness);

        seedRate("USD", "INR", new BigDecimal("85.00000000"), today, false, LocalDateTime.now());
        seedRate("INR", "USD", new BigDecimal("0.01176471"), today, false, LocalDateTime.now());
        seedRate("EUR", "INR", new BigDecimal("92.50000000"), today, false, LocalDateTime.now());
        seedRate("GBP", "INR", new BigDecimal("108.00000000"), today, false, LocalDateTime.now());
        seedRate("AED", "INR", new BigDecimal("23.14000000"), today, false, LocalDateTime.now());
        seedRate("USD", "JPY", new BigDecimal("152.45000000"), today, false, LocalDateTime.now());
        seedRate("USD", "INR", new BigDecimal("83.25000000"), histDate, true, LocalDateTime.now());
    }

    private void seedRate(String base, String target, BigDecimal rate, LocalDate date, boolean historical, LocalDateTime fetchedAt) {
        ExchangeRate r = exchangeRateRepository
                .findTopByBaseCurrencyAndTargetCurrencyAndRateDateOrderByFetchedAtDesc(base, target, date)
                .orElseGet(ExchangeRate::new);
        r.setBaseCurrency(base);
        r.setTargetCurrency(target);
        r.setRate(rate);
        r.setRateDate(date);
        r.setProvider("TEST_DESK_BENCHMARK");
        r.setIsManualOverride(false);
        r.setIsHistorical(historical);
        r.setFetchedAt(fetchedAt);
        exchangeRateRepository.save(r);
    }

    @Test
    void shouldSupportInitial10IsoCurrenciesAndDynamicExtension() {
        List<Currency> all = exchangeRateService.getAllCurrencies();
        List<String> codes = all.stream().map(Currency::getCode).toList();
        assertTrue(codes.containsAll(List.of("INR", "USD", "EUR", "GBP", "AED", "CAD", "AUD", "SGD", "JPY", "SAR")));

        Currency chf = new Currency();
        chf.setCode("CHF");
        chf.setName("Swiss Franc");
        chf.setSymbol("Fr");
        chf.setDecimalPlaces(2);
        chf.setLocaleTag("de-CH");
        Currency saved = exchangeRateService.registerCurrency(chf);
        assertEquals("CHF", saved.getCode());
    }

    @Test
    void shouldConvertInrToUsdAndUsdToInrAndEurToInrAccurately() {
        Map<String, Object> inrToUsd = exchangeRateService.convertCurrency(
                new BigDecimal("85000.00"), "INR", "USD", null, testBusiness.getId(), "tester");
        assertEquals(0, new BigDecimal("1000.00").compareTo((BigDecimal) inrToUsd.get("target_amount")));

        Map<String, Object> usdToInr = exchangeRateService.convertCurrency(
                new BigDecimal("1000.00"), "USD", "INR", null, testBusiness.getId(), "tester");
        assertEquals(0, new BigDecimal("85000.00").compareTo((BigDecimal) usdToInr.get("target_amount")));

        Map<String, Object> eurToInr = exchangeRateService.convertCurrency(
                new BigDecimal("1000.00"), "EUR", "INR", null, testBusiness.getId(), "tester");
        assertEquals(0, new BigDecimal("92500.00").compareTo((BigDecimal) eurToInr.get("target_amount")));
    }

    @Test
    void shouldConvertUsingHistoricalExchangeRate() {
        Map<String, Object> histConv = exchangeRateService.convertCurrency(
                new BigDecimal("1000.00"), "USD", "INR", histDate, testBusiness.getId(), "tester");
        assertEquals(0, new BigDecimal("83250.00").compareTo((BigDecimal) histConv.get("target_amount")));
        assertEquals(histDate.toString(), histConv.get("rate_date"));
    }

    @Test
    void shouldApplyCurrencySpecificDecimalRoundingRules() {
        BigDecimal jpyConverted = (BigDecimal) exchangeRateService
                .convertCurrency(new BigDecimal("100.00"), "USD", "JPY", null, testBusiness.getId(), "tester")
                .get("target_amount");
        assertEquals(0, jpyConverted.scale());
        assertEquals(0, new BigDecimal("15245").compareTo(jpyConverted));

        assertEquals("$1250", CurrencyFormatUtil.formatMoney(new BigDecimal("1250"), "USD"));
        assertEquals("¥15245", CurrencyFormatUtil.formatMoney(new BigDecimal("15245"), "JPY"));
    }

    @Test
    void shouldConsolidateMultiCurrencyMarketRevenuesAccurately() {
        globalFinanceService.recordMarketRevenue(testBusiness.getId(), Map.of(
                "country", "India", "currencyCode", "INR",
                "originalRevenue", "1000000", "originalExpenses", "600000", "growthPercent", "12.0"));
        globalFinanceService.recordMarketRevenue(testBusiness.getId(), Map.of(
                "country", "United States", "currencyCode", "USD",
                "originalRevenue", "15000", "originalExpenses", "5000", "growthPercent", "22.0"));
        globalFinanceService.recordMarketRevenue(testBusiness.getId(), Map.of(
                "country", "United Kingdom", "currencyCode", "GBP",
                "originalRevenue", "8000", "originalExpenses", "3000", "growthPercent", "15.0"));
        globalFinanceService.recordMarketRevenue(testBusiness.getId(), Map.of(
                "country", "UAE", "currencyCode", "AED",
                "originalRevenue", "20000", "originalExpenses", "6000", "growthPercent", "19.0"));

        Map<String, Object> dash = globalFinanceService.getGlobalRevenueDashboard(testBusiness.getId(), "INR");
        assertEquals(0, new BigDecimal("3601800.00").compareTo((BigDecimal) dash.get("consolidated_revenue")));
        assertEquals("INR", dash.get("reporting_currency"));
        assertTrue(((BigDecimal) dash.get("international_revenue_percent")).compareTo(new BigDecimal("70")) > 0);
    }

    @Test
    void shouldPreserveHistoricalTransactionImmutabilityAcrossSettlement() {
        Map<String, Object> created = globalFinanceService.recordTransaction(testBusiness.getId(), Map.of(
                "country", "United States",
                "transactionType", "REVENUE",
                "originalAmount", "10000",
                "originalCurrency", "USD",
                "transactionDate", histDate.toString()
        ), "tester");

        Long txId = ((Number) created.get("id")).longValue();
        assertEquals(0, new BigDecimal("10000.00").compareTo((BigDecimal) created.get("original_amount")));
        assertEquals("USD", created.get("original_currency"));
        assertEquals(0, new BigDecimal("832500.00").compareTo((BigDecimal) created.get("converted_reporting_amount")));

        Map<String, Object> settled = globalFinanceService.settleTransaction(testBusiness.getId(), txId, today, "tester");
        assertEquals(0, new BigDecimal("10000.00").compareTo((BigDecimal) settled.get("original_amount")));
        assertEquals("USD", settled.get("original_currency"));
        assertTrue((Boolean) settled.get("is_settled"));
        assertEquals(0, new BigDecimal("17500.00").compareTo((BigDecimal) settled.get("realized_fx_gain_loss")));
    }

    @Test
    void shouldHandleMissingExchangeRateAndOutdatedCacheExplicitly() {
        // Unknown ISO code must throw explicit FxRateUnavailableException rather than hardcoding
        assertThrows(FxRateUnavailableException.class, () ->
                exchangeRateService.getExchangeRate("XYZ", "ZZZ", LocalDate.of(2015, 1, 1)));

        // Live rate older than 24h when API cannot return it must NOT be treated silently as live -> throws FxRateUnavailableException
        seedRate("ZZP", "INR", new BigDecimal("50.00000000"), today, false, LocalDateTime.now().minusHours(36));
        assertThrows(FxRateUnavailableException.class, () ->
                exchangeRateService.getExchangeRate("ZZP", "INR", null));
    }

    @Test
    void shouldConditionFxRiskImpactOnActualExposureAndHedging() {
        Map<String, Object> zeroExp = globalFinanceService.runCurrencyRiskSimulation(testBusiness.getId(), Map.of(
                "baseCurrency", "USD",
                "quoteCurrency", "INR",
                "shockPercent", "10",
                "revenueExposureSharePercent", "0",
                "supplierCostExposureSharePercent", "0",
                "receivablesExposureAmount", "0",
                "payablesExposureAmount", "0",
                "hedgeRatioPercent", "0"
        ));
        assertEquals(0, BigDecimal.ZERO.compareTo((BigDecimal) zeroExp.get("estimated_profit_impact")));

        Map<String, Object> exposed = globalFinanceService.runCurrencyRiskSimulation(testBusiness.getId(), Map.of(
                "baseCurrency", "USD",
                "quoteCurrency", "INR",
                "shockPercent", "10",
                "revenueExposureSharePercent", "40",
                "supplierCostExposureSharePercent", "10",
                "receivablesExposureAmount", "10000",
                "payablesExposureAmount", "2000",
                "hedgeRatioPercent", "50"
        ));
        assertTrue(((BigDecimal) exposed.get("estimated_revenue_impact")).compareTo(BigDecimal.ZERO) > 0);
        assertTrue(((BigDecimal) exposed.get("unrealized_fx_impact")).compareTo(BigDecimal.ZERO) > 0);
    }

    @Test
    void shouldEnforceMultiTenantFinancialIsolationViaJwtAndMethodSecurity() throws Exception {
        LoginResponse rahulLogin = userService.login(new LoginRequest("rahul", "Rahul@TwinIQ2026!"), "127.0.0.1");
        String jwt = "Bearer " + rahulLogin.getToken();

        // Filter chain isn't applied unless springSecurityFilterChain bean is wired in MockMvcBuilders, so apply it directly:
        MockMvc securedMvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters((jakarta.servlet.Filter) context.getBean("springSecurityFilterChain"))
                .build();

        securedMvc.perform(get("/api/businesses/" + testBusiness.getId() + "/global-revenue")
                        .header("Authorization", jwt))
                .andExpect(status().isForbidden());

        securedMvc.perform(get("/api/businesses/" + testBusiness.getId() + "/transactions")
                        .header("Authorization", jwt))
                .andExpect(status().isForbidden());
    }
}
