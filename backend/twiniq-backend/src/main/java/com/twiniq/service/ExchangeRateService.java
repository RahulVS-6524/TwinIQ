package com.twiniq.service;

import com.twiniq.entity.Currency;
import com.twiniq.entity.CurrencyConversion;
import com.twiniq.entity.ExchangeRate;
import com.twiniq.exception.FxRateUnavailableException;
import com.twiniq.repository.CurrencyConversionRepository;
import com.twiniq.repository.CurrencyRepository;
import com.twiniq.repository.ExchangeRateRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

@Service
public class ExchangeRateService {

    private static final Logger log = LoggerFactory.getLogger(ExchangeRateService.class);
    private static final long LIVE_CACHE_HOURS = 6L;
    private static final long STALE_THRESHOLD_HOURS = 24L;

    private final CurrencyRepository currencyRepository;
    private final ExchangeRateRepository exchangeRateRepository;
    private final CurrencyConversionRepository currencyConversionRepository;
    private final AuditService auditService;
    private final RestClient restClient;
    private final boolean externalApiEnabled;

    public ExchangeRateService(
            CurrencyRepository currencyRepository,
            ExchangeRateRepository exchangeRateRepository,
            CurrencyConversionRepository currencyConversionRepository,
            AuditService auditService,
            @Value("${twiniq.fx.external-enabled:true}") boolean externalApiEnabled) {
        this.currencyRepository = currencyRepository;
        this.exchangeRateRepository = exchangeRateRepository;
        this.currencyConversionRepository = currencyConversionRepository;
        this.auditService = auditService;
        this.externalApiEnabled = externalApiEnabled;

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(4000);
        factory.setReadTimeout(8000);
        this.restClient = RestClient.builder().requestFactory(factory).build();
    }

    @Transactional
    public void ensureDefaultCurrenciesSeeded() {
        List<Currency> defaults = List.of(
                new Currency("INR", "Indian Rupee", "₹", 2, "en-IN", "India"),
                new Currency("USD", "US Dollar", "$", 2, "en-US", "United States"),
                new Currency("EUR", "Euro", "€", 2, "de-DE", "European Union"),
                new Currency("GBP", "British Pound", "£", 2, "en-GB", "United Kingdom"),
                new Currency("AED", "UAE Dirham", "AED", 2, "en-AE", "United Arab Emirates"),
                new Currency("CAD", "Canadian Dollar", "CA$", 2, "en-CA", "Canada"),
                new Currency("AUD", "Australian Dollar", "A$", 2, "en-AU", "Australia"),
                new Currency("SGD", "Singapore Dollar", "S$", 2, "en-SG", "Singapore"),
                new Currency("JPY", "Japanese Yen", "¥", 0, "ja-JP", "Japan"),
                new Currency("SAR", "Saudi Riyal", "SAR", 2, "en-SA", "Saudi Arabia")
        );
        for (Currency c : defaults) {
            if (!currencyRepository.existsById(c.getCode())) {
                currencyRepository.save(c);
            }
        }
    }

    @Transactional
    public List<Currency> getAllCurrencies() {
        ensureDefaultCurrenciesSeeded();
        return currencyRepository.findByIsActiveTrueOrderByCodeAsc();
    }

    @Transactional
    public Currency registerCurrency(Currency currency) {
        ensureDefaultCurrenciesSeeded();
        currency.setCode(currency.getCode().trim().toUpperCase(Locale.ROOT));
        if (currency.getDecimalPlaces() == null) {
            try {
                java.util.Currency jdk = java.util.Currency.getInstance(currency.getCode());
                currency.setDecimalPlaces(Math.max(0, jdk.getDefaultFractionDigits()));
            } catch (Exception e) {
                currency.setDecimalPlaces(2);
            }
        }
        return currencyRepository.save(currency);
    }

    public int getDecimalPlaces(String currencyCode) {
        if (currencyCode == null) return 2;
        String code = currencyCode.trim().toUpperCase(Locale.ROOT);
        return currencyRepository.findById(code)
                .map(Currency::getDecimalPlaces)
                .orElseGet(() -> {
                    try {
                        return Math.max(0, java.util.Currency.getInstance(code).getDefaultFractionDigits());
                    } catch (Exception e) {
                        return 2;
                    }
                });
    }

    public BigDecimal roundForCurrency(BigDecimal amount, String currencyCode) {
        if (amount == null) return BigDecimal.ZERO;
        int decimals = getDecimalPlaces(currencyCode);
        return amount.setScale(decimals, RoundingMode.HALF_UP);
    }

    /**
     * Retrieves an exchange rate (live or historical). Never returns a hardcoded fallback rate.
     * Never silently presents an outdated cached rate (> 24h) as a live rate.
     */
    @Transactional
    public FxRateResult getExchangeRate(String baseCurrency, String targetCurrency, LocalDate historicalDate) {
        ensureDefaultCurrenciesSeeded();
        String base = normalizeCode(baseCurrency);
        String target = normalizeCode(targetCurrency);

        if (base.equals(target)) {
            return new FxRateResult(base, target, BigDecimal.ONE.setScale(8, RoundingMode.HALF_UP),
                    historicalDate != null ? historicalDate : LocalDate.now(),
                    LocalDateTime.now(), "IDENTITY_PARITY", false, false, false, null);
        }

        LocalDate today = LocalDate.now();
        boolean isHistoricalQuery = historicalDate != null && historicalDate.isBefore(today);

        if (isHistoricalQuery) {
            var cachedHist = exchangeRateRepository.findTopByBaseCurrencyAndTargetCurrencyAndRateDateOrderByFetchedAtDesc(
                    base, target, historicalDate);
            if (cachedHist.isPresent()) {
                return toResult(cachedHist.get(), false);
            }
            if (externalApiEnabled) {
                Optional<FxRateResult> fetchedHist = fetchExternalHistoricalRate(base, target, historicalDate);
                if (fetchedHist.isPresent()) {
                    return fetchedHist.get();
                }
            }
            throw new FxRateUnavailableException(
                    "Historical exchange rate unavailable for " + base + "/" + target + " on " + historicalDate
                            + ". External historical provider did not return this pair and no cached historical rate exists.");
        }

        // Live rate lookup: check manual override or fresh cached rate (< 6h)
        var cachedOpt = exchangeRateRepository.findTopByBaseCurrencyAndTargetCurrencyAndIsHistoricalFalseOrderByRateDateDescFetchedAtDesc(
                base, target);

        if (cachedOpt.isPresent()) {
            ExchangeRate cached = cachedOpt.get();
            long ageHours = Duration.between(cached.getFetchedAt(), LocalDateTime.now()).toHours();
            if (Boolean.TRUE.equals(cached.getIsManualOverride()) && ageHours < STALE_THRESHOLD_HOURS) {
                return toResult(cached, false);
            }
            if (ageHours < LIVE_CACHE_HOURS) {
                return toResult(cached, false);
            }
        }

        // Try external live FX providers
        if (externalApiEnabled) {
            Optional<FxRateResult> liveFetched = fetchExternalLiveRate(base, target);
            if (liveFetched.isPresent()) {
                return liveFetched.get();
            }
        }

        // External API unavailable or disabled: if cached rate is fresh (<24h), mark if stale, never silently use outdated (>24h) as live
        if (cachedOpt.isPresent()) {
            ExchangeRate cached = cachedOpt.get();
            long ageHours = Duration.between(cached.getFetchedAt(), LocalDateTime.now()).toHours();
            if (ageHours <= STALE_THRESHOLD_HOURS) {
                return toResult(cached, ageHours >= LIVE_CACHE_HOURS);
            }
            throw new FxRateUnavailableException(
                    "Live exchange rate unavailable for " + base + "/" + target
                            + ". External FX API failed and cached rate from " + cached.getFetchedAt()
                            + " is outdated (>" + STALE_THRESHOLD_HOURS + "h). Use admin override or retry.");
        }

        throw new FxRateUnavailableException(
                "Live exchange rate unavailable for " + base + "/" + target
                        + ". External FX API failed and no cached rate exists.");
    }

    @Transactional
    public Map<String, Object> convertCurrency(
            BigDecimal amount, String fromCurrency, String toCurrency,
            LocalDate historicalDate, Long businessId, String performedBy) {
        if (amount == null) {
            throw new IllegalArgumentException("Amount to convert must not be null.");
        }
        String from = normalizeCode(fromCurrency);
        String to = normalizeCode(toCurrency);
        FxRateResult rateInfo = getExchangeRate(from, to, historicalDate);

        BigDecimal rawConverted = amount.multiply(rateInfo.rate(), MathContext.DECIMAL128);
        int targetDecimals = getDecimalPlaces(to);
        BigDecimal roundedTarget = rawConverted.setScale(targetDecimals, RoundingMode.HALF_UP);

        CurrencyConversion audit = new CurrencyConversion();
        audit.setBusinessId(businessId);
        audit.setSourceAmount(amount.setScale(Math.max(2, getDecimalPlaces(from)), RoundingMode.HALF_UP));
        audit.setSourceCurrency(from);
        audit.setTargetAmount(roundedTarget);
        audit.setTargetCurrency(to);
        audit.setExchangeRate(rateInfo.rate());
        audit.setRateDate(rateInfo.rateDate());
        audit.setProvider(rateInfo.provider());
        audit.setRoundingMode("HALF_UP");
        audit.setConvertedAt(LocalDateTime.now());
        audit.setPerformedBy(performedBy != null ? performedBy : "system");
        currencyConversionRepository.save(audit);

        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("source_amount", audit.getSourceAmount());
        resp.put("source_currency", from);
        resp.put("target_amount", roundedTarget);
        resp.put("target_currency", to);
        resp.put("target_decimal_places", targetDecimals);
        resp.put("exchange_rate", rateInfo.rate());
        resp.put("rate_date", rateInfo.rateDate().toString());
        resp.put("fetched_at", rateInfo.fetchedAt().toString());
        resp.put("provider", rateInfo.provider());
        resp.put("is_stale", rateInfo.isStale());
        resp.put("is_manual_override", rateInfo.isManualOverride());
        resp.put("is_historical", rateInfo.isHistorical());
        return resp;
    }

    @Transactional
    public ExchangeRate setManualOverride(
            String baseCurrency, String targetCurrency, BigDecimal rate,
            LocalDate rateDate, String adminUsername, String reason) {
        ensureDefaultCurrenciesSeeded();
        if (rate == null || rate.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Manual exchange rate must be strictly positive.");
        }
        String base = normalizeCode(baseCurrency);
        String target = normalizeCode(targetCurrency);
        LocalDate effectiveDate = rateDate != null ? rateDate : LocalDate.now();
        boolean isHist = effectiveDate.isBefore(LocalDate.now());

        ExchangeRate er = new ExchangeRate();
        er.setBaseCurrency(base);
        er.setTargetCurrency(target);
        er.setRate(rate.setScale(8, RoundingMode.HALF_UP));
        er.setRateDate(effectiveDate);
        er.setFetchedAt(LocalDateTime.now());
        er.setProvider("MANUAL_OVERRIDE");
        er.setIsManualOverride(true);
        er.setIsHistorical(isHist);
        er.setOverrideBy(adminUsername);
        er.setOverrideReason(reason != null && !reason.isBlank() ? reason : "Authorized manual FX rate override");
        ExchangeRate saved = exchangeRateRepository.save(er);

        // Store inverse rate for symmetric lookup consistency
        ExchangeRate inv = new ExchangeRate();
        inv.setBaseCurrency(target);
        inv.setTargetCurrency(base);
        inv.setRate(BigDecimal.ONE.divide(rate, 8, RoundingMode.HALF_UP));
        inv.setRateDate(effectiveDate);
        inv.setFetchedAt(LocalDateTime.now());
        inv.setProvider("MANUAL_OVERRIDE");
        inv.setIsManualOverride(true);
        inv.setIsHistorical(isHist);
        inv.setOverrideBy(adminUsername);
        inv.setOverrideReason("Inverse of manual override: " + er.getOverrideReason());
        exchangeRateRepository.save(inv);

        if (auditService != null) {
            auditService.logAction(adminUsername, "FX_MANUAL_OVERRIDE", "ExchangeRate", saved.getId(),
                    base + "/" + target + " = " + saved.getRate() + " (" + er.getOverrideReason() + ")", "127.0.0.1");
        }
        return saved;
    }

    @Transactional
    public List<Map<String, Object>> getRateMatrixForBase(String baseCurrency) {
        List<Currency> currencies = getAllCurrencies();
        String base = normalizeCode(baseCurrency);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Currency c : currencies) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("base_currency", base);
            item.put("target_currency", c.getCode());
            item.put("currency_name", c.getName());
            item.put("symbol", c.getSymbol());
            item.put("decimal_places", c.getDecimalPlaces());
            try {
                FxRateResult res = getExchangeRate(base, c.getCode(), null);
                item.put("status", res.isStale() ? "STALE_CACHE" : "AVAILABLE");
                item.put("rate", res.rate());
                item.put("rate_date", res.rateDate().toString());
                item.put("fetched_at", res.fetchedAt().toString());
                item.put("provider", res.provider());
                item.put("is_stale", res.isStale());
                item.put("is_manual_override", res.isManualOverride());
            } catch (FxRateUnavailableException ex) {
                item.put("status", "UNAVAILABLE");
                item.put("error", ex.getMessage());
            }
            rows.add(item);
        }
        return rows;
    }

    public List<ExchangeRate> getRecentRateHistory() {
        return exchangeRateRepository.findTop50ByOrderByFetchedAtDesc();
    }

    public List<CurrencyConversion> getRecentConversions(Long businessId) {
        if (businessId != null) {
            return currencyConversionRepository.findTop30ByBusinessIdOrderByConvertedAtDesc(businessId);
        }
        return currencyConversionRepository.findTop30ByOrderByConvertedAtDesc();
    }

    @SuppressWarnings("unchecked")
    protected Optional<FxRateResult> fetchExternalLiveRate(String base, String target) {
        // Provider 1: Open Exchange Rates (covers all 160+ ISO 4217 currencies including AED, SAR, INR, USD, EUR, GBP, JPY)
        try {
            Map<String, Object> resp = restClient.get()
                    .uri("https://open.er-api.com/v6/latest/{base}", base)
                    .retrieve()
                    .body(Map.class);
            if (resp != null && "success".equalsIgnoreCase(String.valueOf(resp.get("result"))) && resp.get("rates") instanceof Map<?, ?> rates) {
                Object val = rates.get(target);
                if (val != null) {
                    BigDecimal bdRate = new BigDecimal(String.valueOf(val)).setScale(8, RoundingMode.HALF_UP);
                    LocalDateTime now = LocalDateTime.now();
                    LocalDate date = LocalDate.now();
                    cacheBatchRates(base, rates, date, now, "OPEN_ER_API", false);
                    return Optional.of(new FxRateResult(base, target, bdRate, date, now, "OPEN_ER_API", false, false, false, null));
                }
            }
        } catch (Exception ex) {
            log.warn("OPEN_ER_API live fetch failed for {}/{}: {}", base, target, ex.getMessage());
        }

        // Provider 2: Frankfurter ECB API fallback
        try {
            Map<String, Object> resp = restClient.get()
                    .uri("https://api.frankfurter.dev/v1/latest?base={base}&symbols={target}", base, target)
                    .retrieve()
                    .body(Map.class);
            if (resp != null && resp.get("rates") instanceof Map<?, ?> rates && rates.get(target) != null) {
                BigDecimal bdRate = new BigDecimal(String.valueOf(rates.get(target))).setScale(8, RoundingMode.HALF_UP);
                LocalDate date = resp.get("date") != null ? LocalDate.parse(String.valueOf(resp.get("date"))) : LocalDate.now();
                LocalDateTime now = LocalDateTime.now();
                cacheSingleRate(base, target, bdRate, date, now, "FRANKFURTER_ECB", false);
                return Optional.of(new FxRateResult(base, target, bdRate, date, now, "FRANKFURTER_ECB", false, false, false, null));
            }
        } catch (Exception ex) {
            log.warn("FRANKFURTER_ECB live fetch failed for {}/{}: {}", base, target, ex.getMessage());
        }
        return Optional.empty();
    }

    @SuppressWarnings("unchecked")
    protected Optional<FxRateResult> fetchExternalHistoricalRate(String base, String target, LocalDate date) {
        try {
            Map<String, Object> resp = restClient.get()
                    .uri("https://api.frankfurter.dev/v1/{date}?base={base}&symbols={target}", date.toString(), base, target)
                    .retrieve()
                    .body(Map.class);
            if (resp != null && resp.get("rates") instanceof Map<?, ?> rates && rates.get(target) != null) {
                BigDecimal bdRate = new BigDecimal(String.valueOf(rates.get(target))).setScale(8, RoundingMode.HALF_UP);
                LocalDate actualDate = resp.get("date") != null ? LocalDate.parse(String.valueOf(resp.get("date"))) : date;
                LocalDateTime now = LocalDateTime.now();
                cacheSingleRate(base, target, bdRate, date, now, "FRANKFURTER_ECB_HISTORICAL", true);
                return Optional.of(new FxRateResult(base, target, bdRate, actualDate, now, "FRANKFURTER_ECB_HISTORICAL", false, false, true, null));
            }
        } catch (Exception ex) {
            log.warn("FRANKFURTER_ECB historical fetch failed for {}/{} on {}: {}", base, target, date, ex.getMessage());
        }
        return Optional.empty();
    }

    private void cacheBatchRates(String base, Map<?, ?> rates, LocalDate date, LocalDateTime fetchedAt, String provider, boolean historical) {
        List<Currency> known = currencyRepository.findByIsActiveTrueOrderByCodeAsc();
        Set<String> knownCodes = new HashSet<>();
        for (Currency c : known) knownCodes.add(c.getCode());

        for (Map.Entry<?, ?> entry : rates.entrySet()) {
            String target = String.valueOf(entry.getKey()).toUpperCase(Locale.ROOT);
            if (!knownCodes.contains(target) || target.equals(base) || entry.getValue() == null) continue;
            try {
                BigDecimal r = new BigDecimal(String.valueOf(entry.getValue())).setScale(8, RoundingMode.HALF_UP);
                cacheSingleRate(base, target, r, date, fetchedAt, provider, historical);
            } catch (Exception ignored) {}
        }
    }

    private void cacheSingleRate(String base, String target, BigDecimal rate, LocalDate date, LocalDateTime fetchedAt, String provider, boolean historical) {
        ExchangeRate er = new ExchangeRate();
        er.setBaseCurrency(base);
        er.setTargetCurrency(target);
        er.setRate(rate);
        er.setRateDate(date);
        er.setFetchedAt(fetchedAt);
        er.setProvider(provider);
        er.setIsManualOverride(false);
        er.setIsHistorical(historical);
        exchangeRateRepository.save(er);
    }

    private FxRateResult toResult(ExchangeRate er, boolean isStale) {
        return new FxRateResult(
                er.getBaseCurrency(),
                er.getTargetCurrency(),
                er.getRate(),
                er.getRateDate(),
                er.getFetchedAt(),
                er.getProvider(),
                isStale,
                Boolean.TRUE.equals(er.getIsManualOverride()),
                Boolean.TRUE.equals(er.getIsHistorical()),
                er.getOverrideReason()
        );
    }

    private String normalizeCode(String code) {
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException("Currency code must not be blank.");
        }
        return code.trim().toUpperCase(Locale.ROOT);
    }

    public record FxRateResult(
            String baseCurrency,
            String targetCurrency,
            BigDecimal rate,
            LocalDate rateDate,
            LocalDateTime fetchedAt,
            String provider,
            boolean isStale,
            boolean isManualOverride,
            boolean isHistorical,
            String overrideReason
    ) {}
}
