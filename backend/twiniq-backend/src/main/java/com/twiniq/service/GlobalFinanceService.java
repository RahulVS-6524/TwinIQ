package com.twiniq.service;

import com.twiniq.dto.BusinessResponse;
import com.twiniq.entity.*;
import com.twiniq.exception.FxRateUnavailableException;
import com.twiniq.exception.ResourceNotFoundException;
import com.twiniq.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

@Service
public class GlobalFinanceService {

    private final BusinessRepository businessRepository;
    private final BusinessDNARepository businessDNARepository;
    private final InternationalTransactionRepository transactionRepository;
    private final MarketRevenueRepository marketRevenueRepository;
    private final GlobalRevenueTargetRepository targetRepository;
    private final ForeignExchangeExposureRepository exposureRepository;
    private final CurrencyRiskScenarioRepository riskScenarioRepository;
    private final ExchangeRateService exchangeRateService;
    private final MlEngineClientService mlEngineClientService;
    private final AuditService auditService;

    public GlobalFinanceService(
            BusinessRepository businessRepository,
            BusinessDNARepository businessDNARepository,
            InternationalTransactionRepository transactionRepository,
            MarketRevenueRepository marketRevenueRepository,
            GlobalRevenueTargetRepository targetRepository,
            ForeignExchangeExposureRepository exposureRepository,
            CurrencyRiskScenarioRepository riskScenarioRepository,
            ExchangeRateService exchangeRateService,
            MlEngineClientService mlEngineClientService,
            AuditService auditService) {
        this.businessRepository = businessRepository;
        this.businessDNARepository = businessDNARepository;
        this.transactionRepository = transactionRepository;
        this.marketRevenueRepository = marketRevenueRepository;
        this.targetRepository = targetRepository;
        this.exposureRepository = exposureRepository;
        this.riskScenarioRepository = riskScenarioRepository;
        this.exchangeRateService = exchangeRateService;
        this.mlEngineClientService = mlEngineClientService;
        this.auditService = auditService;
    }

    // -------------------------------------------------------------------------
    // 1. Business Country & Multi-Currency Configuration
    // -------------------------------------------------------------------------
    @Transactional
    public BusinessResponse updateCurrencyConfig(Long businessId, Map<String, Object> body, String actor) {
        Business biz = getBusinessOrThrow(businessId);
        if (body.get("country") != null) biz.setCountry(String.valueOf(body.get("country")).trim());
        if (body.get("primaryOperatingCurrency") != null) {
            biz.setPrimaryOperatingCurrency(String.valueOf(body.get("primaryOperatingCurrency")).trim().toUpperCase(Locale.ROOT));
        }
        if (body.get("reportingCurrency") != null) {
            biz.setReportingCurrency(String.valueOf(body.get("reportingCurrency")).trim().toUpperCase(Locale.ROOT));
        }
        if (body.get("supportedCurrencies") != null) {
            biz.setSupportedCurrencies(String.valueOf(body.get("supportedCurrencies")).trim().toUpperCase(Locale.ROOT));
        }
        if (body.get("accountingPolicy") != null) {
            biz.setAccountingPolicy(String.valueOf(body.get("accountingPolicy")).trim());
        }
        if (body.get("fxTranslationMethod") != null) {
            biz.setFxTranslationMethod(String.valueOf(body.get("fxTranslationMethod")).trim());
        }
        if (body.get("currencyDisplayLocale") != null) {
            biz.setCurrencyDisplayLocale(String.valueOf(body.get("currencyDisplayLocale")).trim());
        }
        Business saved = businessRepository.save(biz);
        if (auditService != null) {
            auditService.logAction(actor != null ? actor : "system", "UPDATE_CURRENCY_CONFIG", "Business", businessId,
                    "Country=" + saved.getCountry() + ", Operating=" + saved.getPrimaryOperatingCurrency()
                            + ", Reporting=" + saved.getReportingCurrency(), "127.0.0.1");
        }
        return BusinessResponse.fromEntity(saved);
    }

    // -------------------------------------------------------------------------
    // 2. Multi-Currency Transactions (Immutable Original Values)
    // -------------------------------------------------------------------------
    @Transactional
    public Map<String, Object> recordTransaction(Long businessId, Map<String, Object> req, String actor) {
        Business biz = getBusinessOrThrow(businessId);
        String reportingCurrency = effectiveReportingCurrency(biz);

        BigDecimal originalAmount = toBigDecimal(req.get("originalAmount"));
        if (originalAmount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("originalAmount must be strictly positive.");
        }
        String originalCurrency = strOr(req.get("originalCurrency"), biz.getPrimaryOperatingCurrency()).toUpperCase(Locale.ROOT);
        String settlementCurrency = strOr(req.get("settlementCurrency"), originalCurrency).toUpperCase(Locale.ROOT);
        String country = strOr(req.get("country"), biz.getCountry());
        String txType = strOr(req.get("transactionType"), "REVENUE").toUpperCase(Locale.ROOT);
        String marketRegion = country.equalsIgnoreCase(biz.getCountry()) ? "DOMESTIC" : "INTERNATIONAL";
        if (req.get("marketRegion") != null) {
            marketRegion = String.valueOf(req.get("marketRegion")).trim().toUpperCase(Locale.ROOT);
        }

        LocalDate txDate = req.get("transactionDate") != null
                ? LocalDate.parse(String.valueOf(req.get("transactionDate")))
                : LocalDate.now();
        boolean isSettled = Boolean.TRUE.equals(req.get("isSettled"));

        // Use historical rate if transactionDate is in the past, or live rate for today
        ExchangeRateService.FxRateResult fx = exchangeRateService.getExchangeRate(originalCurrency, reportingCurrency, txDate);
        BigDecimal scaledOrig = exchangeRateService.roundForCurrency(originalAmount, originalCurrency);
        BigDecimal converted = exchangeRateService.roundForCurrency(
                scaledOrig.multiply(fx.rate(), MathContext.DECIMAL128), reportingCurrency);

        InternationalTransaction tx = new InternationalTransaction();
        tx.setBusiness(biz);
        tx.setTransactionReference(strOr(req.get("transactionReference"), "TX-" + System.currentTimeMillis()));
        tx.setCountry(country);
        tx.setMarketRegion(marketRegion);
        tx.setTransactionType(txType);
        tx.setOriginalAmount(scaledOrig);
        tx.setOriginalCurrency(originalCurrency);
        tx.setSettlementCurrency(settlementCurrency);
        tx.setConvertedReportingAmount(converted);
        tx.setReportingCurrency(reportingCurrency);
        tx.setExchangeRate(fx.rate());
        tx.setExchangeRateDate(fx.rateDate());
        tx.setExchangeRateProvider(fx.provider());
        tx.setIsSettled(isSettled);
        tx.setTransactionDate(txDate);
        tx.setNotes(req.get("notes") != null ? String.valueOf(req.get("notes")) : null);

        if (isSettled) {
            tx.setSettlementExchangeRate(fx.rate());
            tx.setSettlementAmount(converted);
            tx.setRealizedFxGainLoss(BigDecimal.ZERO);
            tx.setUnrealizedFxGainLoss(BigDecimal.ZERO);
        } else {
            // Compute current mark-to-market unrealized FX gain/loss vs live spot rate if available
            BigDecimal unrealized = BigDecimal.ZERO;
            try {
                ExchangeRateService.FxRateResult spot = exchangeRateService.getExchangeRate(originalCurrency, reportingCurrency, null);
                BigDecimal currentVal = exchangeRateService.roundForCurrency(
                        scaledOrig.multiply(spot.rate(), MathContext.DECIMAL128), reportingCurrency);
                boolean isLiability = "EXPENSE".equals(txType) || "SUPPLIER_PAYMENT".equals(txType) || "OPERATING_COST".equals(txType);
                unrealized = isLiability ? converted.subtract(currentVal) : currentVal.subtract(converted);
            } catch (FxRateUnavailableException ignored) {
            }
            tx.setUnrealizedFxGainLoss(exchangeRateService.roundForCurrency(unrealized, reportingCurrency));
            tx.setRealizedFxGainLoss(BigDecimal.ZERO);
        }

        InternationalTransaction saved = transactionRepository.save(tx);
        if (auditService != null) {
            auditService.logAction(actor != null ? actor : "system", "RECORD_INTL_TX", "InternationalTransaction",
                    saved.getId(), saved.getOriginalCurrency() + " " + saved.getOriginalAmount() + " -> " + reportingCurrency + " " + saved.getConvertedReportingAmount(), "127.0.0.1");
        }
        return toTxMap(saved);
    }

    @Transactional
    public Map<String, Object> settleTransaction(Long businessId, Long txId, LocalDate settlementDate, String actor) {
        Business biz = getBusinessOrThrow(businessId);
        InternationalTransaction tx = transactionRepository.findById(txId)
                .orElseThrow(() -> new ResourceNotFoundException("Transaction not found: " + txId));
        if (!tx.getBusiness().getId().equals(businessId)) {
            throw new ResourceNotFoundException("Transaction does not belong to business: " + businessId);
        }
        // Original amount & original currency remain untouched (immutable)!
        LocalDate effDate = settlementDate != null ? settlementDate : LocalDate.now();
        ExchangeRateService.FxRateResult spot = exchangeRateService.getExchangeRate(
                tx.getOriginalCurrency(), tx.getReportingCurrency(), effDate);

        BigDecimal settledReporting = exchangeRateService.roundForCurrency(
                tx.getOriginalAmount().multiply(spot.rate(), MathContext.DECIMAL128), tx.getReportingCurrency());
        boolean isLiability = "EXPENSE".equals(tx.getTransactionType())
                || "SUPPLIER_PAYMENT".equals(tx.getTransactionType())
                || "OPERATING_COST".equals(tx.getTransactionType());

        BigDecimal realizedGainLoss = isLiability
                ? tx.getConvertedReportingAmount().subtract(settledReporting)
                : settledReporting.subtract(tx.getConvertedReportingAmount());

        tx.setIsSettled(true);
        tx.setSettlementExchangeRate(spot.rate());
        tx.setSettlementAmount(settledReporting);
        tx.setRealizedFxGainLoss(exchangeRateService.roundForCurrency(realizedGainLoss, tx.getReportingCurrency()));
        tx.setUnrealizedFxGainLoss(BigDecimal.ZERO);
        InternationalTransaction saved = transactionRepository.save(tx);
        if (auditService != null) {
            auditService.logAction(actor != null ? actor : "system", "SETTLE_INTL_TX", "InternationalTransaction",
                    saved.getId(), "Realized FX G/L: " + saved.getReportingCurrency() + " " + saved.getRealizedFxGainLoss(), "127.0.0.1");
        }
        return toTxMap(saved);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getTransactions(Long businessId) {
        getBusinessOrThrow(businessId);
        return transactionRepository.findByBusiness_IdOrderByTransactionDateDescCreatedAtDesc(businessId)
                .stream().map(this::toTxMap).toList();
    }

    // -------------------------------------------------------------------------
    // 3. Global Revenue Dashboard & Geographical BI
    // -------------------------------------------------------------------------
    @Transactional
    public Map<String, Object> recordMarketRevenue(Long businessId, Map<String, Object> req) {
        Business biz = getBusinessOrThrow(businessId);
        String reportingCurrency = effectiveReportingCurrency(biz);
        String country = strOr(req.get("country"), biz.getCountry());
        String currencyCode = strOr(req.get("currencyCode"), biz.getPrimaryOperatingCurrency()).toUpperCase(Locale.ROOT);
        String marketType = country.equalsIgnoreCase(biz.getCountry()) ? "DOMESTIC" : "INTERNATIONAL";
        if (req.get("marketType") != null) {
            marketType = String.valueOf(req.get("marketType")).trim().toUpperCase(Locale.ROOT);
        }

        BigDecimal origRev = exchangeRateService.roundForCurrency(toBigDecimal(req.get("originalRevenue")), currencyCode);
        BigDecimal origExp = exchangeRateService.roundForCurrency(toBigDecimal(req.get("originalExpenses")), currencyCode);

        ExchangeRateService.FxRateResult fx = exchangeRateService.getExchangeRate(currencyCode, reportingCurrency, null);
        BigDecimal consRev = exchangeRateService.roundForCurrency(origRev.multiply(fx.rate(), MathContext.DECIMAL128), reportingCurrency);
        BigDecimal consExp = exchangeRateService.roundForCurrency(origExp.multiply(fx.rate(), MathContext.DECIMAL128), reportingCurrency);

        MarketRevenue mr = new MarketRevenue();
        mr.setBusiness(biz);
        mr.setCountry(country);
        mr.setMarketType(marketType);
        mr.setPeriodLabel(strOr(req.get("periodLabel"), LocalDate.now().getYear() + "-Q" + ((LocalDate.now().getMonthValue() - 1) / 3 + 1)));
        mr.setCurrencyCode(currencyCode);
        mr.setOriginalRevenue(origRev);
        mr.setOriginalExpenses(origExp);
        mr.setConsolidatedRevenue(consRev);
        mr.setConsolidatedExpenses(consExp);
        mr.setReportingCurrency(reportingCurrency);
        mr.setExchangeRate(fx.rate());
        mr.setExchangeRateDate(fx.rateDate());
        mr.setExchangeRateProvider(fx.provider());
        mr.setCustomerCount(req.get("customerCount") instanceof Number n ? n.intValue() : 0);
        mr.setCustomerAcquisitionCost(toBigDecimal(req.get("customerAcquisitionCost")));
        mr.setGrowthPercent(toBigDecimal(req.get("growthPercent")).setScale(2, RoundingMode.HALF_UP));

        return toMarketMap(marketRevenueRepository.save(mr));
    }

    @Transactional
    public Map<String, Object> getGlobalRevenueDashboard(Long businessId, String overrideReportingCurrency) {
        Business biz = getBusinessOrThrow(businessId);
        String reportingCurrency = (overrideReportingCurrency != null && !overrideReportingCurrency.isBlank())
                ? overrideReportingCurrency.trim().toUpperCase(Locale.ROOT)
                : effectiveReportingCurrency(biz);

        List<MarketRevenue> markets = marketRevenueRepository.findByBusiness_IdOrderByRecordedAtDesc(businessId);
        List<GlobalRevenueTarget> targets = targetRepository.findByBusiness_IdOrderByCreatedAtDesc(businessId);

        BigDecimal totalConsolidatedRev = BigDecimal.ZERO;
        BigDecimal totalConsolidatedExp = BigDecimal.ZERO;
        BigDecimal internationalRev = BigDecimal.ZERO;
        BigDecimal domesticRev = BigDecimal.ZERO;

        Map<String, BigDecimal> byCountryConsolidated = new LinkedHashMap<>();
        Map<String, BigDecimal> byCountryProfit = new LinkedHashMap<>();
        Map<String, String> byCountryCurrency = new LinkedHashMap<>();
        Map<String, BigDecimal> byCountryOriginal = new LinkedHashMap<>();
        Map<String, BigDecimal> byCurrencyOriginal = new LinkedHashMap<>();
        Map<String, BigDecimal> byCurrencyConsolidated = new LinkedHashMap<>();
        List<Map<String, Object>> marketRows = new ArrayList<>();
        List<String> fxWarnings = new ArrayList<>();

        for (MarketRevenue m : markets) {
            BigDecimal convRev;
            BigDecimal convExp;
            BigDecimal rateUsed;
            LocalDate rateDate;
            String provider;
            boolean isStale = false;

            if (reportingCurrency.equalsIgnoreCase(m.getCurrencyCode())) {
                convRev = m.getOriginalRevenue();
                convExp = m.getOriginalExpenses();
                rateUsed = BigDecimal.ONE.setScale(8, RoundingMode.HALF_UP);
                rateDate = LocalDate.now();
                provider = "IDENTITY_PARITY";
            } else {
                try {
                    ExchangeRateService.FxRateResult fx = exchangeRateService.getExchangeRate(m.getCurrencyCode(), reportingCurrency, null);
                    convRev = exchangeRateService.roundForCurrency(m.getOriginalRevenue().multiply(fx.rate(), MathContext.DECIMAL128), reportingCurrency);
                    convExp = exchangeRateService.roundForCurrency(m.getOriginalExpenses().multiply(fx.rate(), MathContext.DECIMAL128), reportingCurrency);
                    rateUsed = fx.rate();
                    rateDate = fx.rateDate();
                    provider = fx.provider();
                    isStale = fx.isStale();
                    if (isStale) fxWarnings.add("Stale cached rate used for " + m.getCurrencyCode() + "/" + reportingCurrency);
                } catch (FxRateUnavailableException ex) {
                    // Preserve recorded consolidated value when target currency matches stored reportingCurrency, else flag warning
                    if (reportingCurrency.equalsIgnoreCase(m.getReportingCurrency())) {
                        convRev = m.getConsolidatedRevenue();
                        convExp = m.getConsolidatedExpenses();
                        rateUsed = m.getExchangeRate();
                        rateDate = m.getExchangeRateDate();
                        provider = m.getExchangeRateProvider() + " (HISTORICAL_RECORDED)";
                    } else {
                        convRev = BigDecimal.ZERO;
                        convExp = BigDecimal.ZERO;
                        rateUsed = BigDecimal.ZERO;
                        rateDate = m.getExchangeRateDate();
                        provider = "UNAVAILABLE";
                        fxWarnings.add("FX rate unavailable for " + m.getCurrencyCode() + "->" + reportingCurrency);
                    }
                }
            }

            totalConsolidatedRev = totalConsolidatedRev.add(convRev);
            totalConsolidatedExp = totalConsolidatedExp.add(convExp);
            if ("INTERNATIONAL".equalsIgnoreCase(m.getMarketType())) {
                internationalRev = internationalRev.add(convRev);
            } else {
                domesticRev = domesticRev.add(convRev);
            }

            byCountryConsolidated.merge(m.getCountry(), convRev, BigDecimal::add);
            byCountryProfit.merge(m.getCountry(), convRev.subtract(convExp), BigDecimal::add);
            byCountryCurrency.putIfAbsent(m.getCountry(), m.getCurrencyCode());
            byCountryOriginal.merge(m.getCountry(), m.getOriginalRevenue(), BigDecimal::add);
            byCurrencyOriginal.merge(m.getCurrencyCode(), m.getOriginalRevenue(), BigDecimal::add);
            byCurrencyConsolidated.merge(m.getCurrencyCode(), convRev, BigDecimal::add);

            Map<String, Object> row = toMarketMap(m);
            row.put("active_reporting_currency", reportingCurrency);
            row.put("active_consolidated_revenue", convRev);
            row.put("active_consolidated_expenses", convExp);
            row.put("active_consolidated_profit", convRev.subtract(convExp));
            row.put("active_exchange_rate", rateUsed);
            row.put("active_rate_date", rateDate.toString());
            row.put("active_provider", provider);
            row.put("is_stale_rate", isStale);
            marketRows.add(row);
        }

        BigDecimal intlPct = totalConsolidatedRev.compareTo(BigDecimal.ZERO) > 0
                ? internationalRev.divide(totalConsolidatedRev, 4, RoundingMode.HALF_UP)
                    .multiply(BigDecimal.valueOf(100)).setScale(2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO;

        BigDecimal totalTargetCons = targets.stream().map(GlobalRevenueTarget::getConsolidatedTargetAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalTargetAct = targets.stream().map(GlobalRevenueTarget::getConsolidatedActualAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal targetAchievementPct = totalTargetCons.compareTo(BigDecimal.ZERO) > 0
                ? totalTargetAct.divide(totalTargetCons, 4, RoundingMode.HALF_UP).multiply(BigDecimal.valueOf(100)).setScale(2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO;

        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("business_id", businessId);
        resp.put("business_name", biz.getBusinessName());
        resp.put("home_country", biz.getCountry());
        resp.put("primary_operating_currency", biz.getPrimaryOperatingCurrency());
        resp.put("reporting_currency", reportingCurrency);
        resp.put("consolidated_revenue", exchangeRateService.roundForCurrency(totalConsolidatedRev, reportingCurrency));
        resp.put("consolidated_expenses", exchangeRateService.roundForCurrency(totalConsolidatedExp, reportingCurrency));
        resp.put("consolidated_profit", exchangeRateService.roundForCurrency(totalConsolidatedRev.subtract(totalConsolidatedExp), reportingCurrency));
        resp.put("domestic_revenue", exchangeRateService.roundForCurrency(domesticRev, reportingCurrency));
        resp.put("international_revenue", exchangeRateService.roundForCurrency(internationalRev, reportingCurrency));
        resp.put("international_revenue_percent", intlPct);
        resp.put("target_achievement_percent", targetAchievementPct);
        resp.put("revenue_by_country", byCountryConsolidated);
        resp.put("profit_by_country", byCountryProfit);
        resp.put("original_revenue_by_country", byCountryOriginal);
        resp.put("currency_by_country", byCountryCurrency);
        resp.put("revenue_by_currency_original", byCurrencyOriginal);
        resp.put("revenue_by_currency_consolidated", byCurrencyConsolidated);
        resp.put("markets", marketRows);
        resp.put("fx_warnings", fxWarnings);
        return resp;
    }

    // -------------------------------------------------------------------------
    // 4. Global Revenue Target Planner
    // -------------------------------------------------------------------------
    @Transactional
    public Map<String, Object> createGlobalTarget(Long businessId, Map<String, Object> req) {
        Business biz = getBusinessOrThrow(businessId);
        String reportingCurrency = effectiveReportingCurrency(biz);
        String targetCurrency = strOr(req.get("targetCurrency"), biz.getPrimaryOperatingCurrency()).toUpperCase(Locale.ROOT);
        BigDecimal targetAmt = exchangeRateService.roundForCurrency(toBigDecimal(req.get("targetAmount")), targetCurrency);
        BigDecimal actualAmt = exchangeRateService.roundForCurrency(toBigDecimal(req.get("actualAmount")), targetCurrency);
        if (targetAmt.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("targetAmount must be strictly positive.");
        }

        ExchangeRateService.FxRateResult fx = exchangeRateService.getExchangeRate(targetCurrency, reportingCurrency, null);
        BigDecimal consTarget = exchangeRateService.roundForCurrency(targetAmt.multiply(fx.rate(), MathContext.DECIMAL128), reportingCurrency);
        BigDecimal consActual = exchangeRateService.roundForCurrency(actualAmt.multiply(fx.rate(), MathContext.DECIMAL128), reportingCurrency);
        BigDecimal achPct = targetAmt.compareTo(BigDecimal.ZERO) > 0
                ? actualAmt.divide(targetAmt, 4, RoundingMode.HALF_UP).multiply(BigDecimal.valueOf(100)).setScale(2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO;

        GlobalRevenueTarget t = new GlobalRevenueTarget();
        t.setBusiness(biz);
        t.setCountry(strOr(req.get("country"), biz.getCountry()));
        t.setPeriodType(strOr(req.get("periodType"), "QUARTERLY").toUpperCase(Locale.ROOT));
        t.setPeriodLabel(strOr(req.get("periodLabel"), "2026-Q4"));
        t.setTargetCurrency(targetCurrency);
        t.setTargetAmount(targetAmt);
        t.setActualAmount(actualAmt);
        t.setReportingCurrency(reportingCurrency);
        t.setConsolidatedTargetAmount(consTarget);
        t.setConsolidatedActualAmount(consActual);
        t.setAchievementPercent(achPct);
        t.setExchangeRateUsed(fx.rate());
        t.setExchangeRateDate(fx.rateDate());

        return toTargetMap(targetRepository.save(t));
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getGlobalTargets(Long businessId) {
        getBusinessOrThrow(businessId);
        return targetRepository.findByBusiness_IdOrderByCreatedAtDesc(businessId).stream().map(this::toTargetMap).toList();
    }

    // -------------------------------------------------------------------------
    // 5. Foreign Exchange Exposure & Currency Risk Simulation Engine
    // -------------------------------------------------------------------------
    @Transactional
    public Map<String, Object> createExposure(Long businessId, Map<String, Object> req) {
        Business biz = getBusinessOrThrow(businessId);
        String reportingCurrency = effectiveReportingCurrency(biz);
        String expCurrency = strOr(req.get("exposureCurrency"), "USD").toUpperCase(Locale.ROOT);
        BigDecimal notional = exchangeRateService.roundForCurrency(toBigDecimal(req.get("notionalAmount")), expCurrency);
        ExchangeRateService.FxRateResult spot = exchangeRateService.getExchangeRate(expCurrency, reportingCurrency, null);
        BigDecimal bookedRate = req.get("bookedRate") != null && toBigDecimal(req.get("bookedRate")).compareTo(BigDecimal.ZERO) > 0
                ? toBigDecimal(req.get("bookedRate")).setScale(8, RoundingMode.HALF_UP)
                : spot.rate();
        BigDecimal hedgeRatio = toBigDecimal(req.get("hedgeRatioPercent")).setScale(2, RoundingMode.HALF_UP);
        String expType = strOr(req.get("exposureType"), "RECEIVABLE").toUpperCase(Locale.ROOT);
        String settlementStatus = strOr(req.get("settlementStatus"), "UNREALIZED").toUpperCase(Locale.ROOT);

        BigDecimal rateDiff = spot.rate().subtract(bookedRate);
        boolean isPayable = "PAYABLE".equals(expType) || "SUPPLIER_CONTRACT".equals(expType);
        BigDecimal rawGainLoss = isPayable ? notional.multiply(rateDiff.negate(), MathContext.DECIMAL128)
                : notional.multiply(rateDiff, MathContext.DECIMAL128);
        BigDecimal unhedgedFactor = BigDecimal.ONE.subtract(
                hedgeRatio.divide(BigDecimal.valueOf(100), 4, RoundingMode.HALF_UP)).max(BigDecimal.ZERO);
        BigDecimal netGainLoss = exchangeRateService.roundForCurrency(rawGainLoss.multiply(unhedgedFactor, MathContext.DECIMAL128), reportingCurrency);

        ForeignExchangeExposure exp = new ForeignExchangeExposure();
        exp.setBusiness(biz);
        exp.setExposureType(expType);
        exp.setCounterpartyCountry(strOr(req.get("counterpartyCountry"), "United States"));
        exp.setExposureCurrency(expCurrency);
        exp.setReportingCurrency(reportingCurrency);
        exp.setNotionalAmount(notional);
        exp.setBookedRate(bookedRate);
        exp.setCurrentRate(spot.rate());
        exp.setSettlementStatus(settlementStatus);
        if ("REALIZED".equals(settlementStatus)) {
            exp.setRealizedGainLoss(netGainLoss);
            exp.setUnrealizedGainLoss(BigDecimal.ZERO);
        } else {
            exp.setUnrealizedGainLoss(netGainLoss);
            exp.setRealizedGainLoss(BigDecimal.ZERO);
        }
        exp.setHedgeRatioPercent(hedgeRatio);
        if (req.get("maturityDate") != null) {
            exp.setMaturityDate(LocalDate.parse(String.valueOf(req.get("maturityDate"))));
        }

        return toExposureMap(exposureRepository.save(exp));
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getExposures(Long businessId) {
        getBusinessOrThrow(businessId);
        return exposureRepository.findByBusiness_IdOrderByUpdatedAtDesc(businessId).stream().map(this::toExposureMap).toList();
    }

    @Transactional
    public Map<String, Object> runCurrencyRiskSimulation(Long businessId, Map<String, Object> req) {
        Business biz = getBusinessOrThrow(businessId);
        BusinessDNA dna = businessDNARepository.findByBusiness_Id(businessId).orElse(null);
        String reportingCurrency = effectiveReportingCurrency(biz);

        String baseCurrency = strOr(req.get("baseCurrency"), "USD").toUpperCase(Locale.ROOT);
        String quoteCurrency = strOr(req.get("quoteCurrency"), reportingCurrency).toUpperCase(Locale.ROOT);
        BigDecimal shockPct = toBigDecimal(req.get("shockPercent")).setScale(2, RoundingMode.HALF_UP);
        BigDecimal revSharePct = toBigDecimal(req.get("revenueExposureSharePercent")).setScale(2, RoundingMode.HALF_UP);
        BigDecimal costSharePct = toBigDecimal(req.get("supplierCostExposureSharePercent")).setScale(2, RoundingMode.HALF_UP);
        BigDecimal receivablesAmt = toBigDecimal(req.get("receivablesExposureAmount"));
        BigDecimal payablesAmt = toBigDecimal(req.get("payablesExposureAmount"));
        BigDecimal hedgeRatioPct = req.get("hedgeRatioPercent") != null ? toBigDecimal(req.get("hedgeRatioPercent")) : BigDecimal.ZERO;

        BigDecimal baseRevenue = (dna != null && dna.getRevenue() != null) ? dna.getRevenue() : BigDecimal.valueOf(1500000);
        BigDecimal baseMarginPct = (dna != null && dna.getProfitMargin() != null) ? dna.getProfitMargin() : BigDecimal.valueOf(18);
        BigDecimal baseCosts = baseRevenue.multiply(
                BigDecimal.ONE.subtract(baseMarginPct.divide(BigDecimal.valueOf(100), 4, RoundingMode.HALF_UP)),
                MathContext.DECIMAL128);

        BigDecimal shockFactor = shockPct.divide(BigDecimal.valueOf(100), 6, RoundingMode.HALF_UP);
        BigDecimal unhedgedFactor = BigDecimal.ONE.subtract(
                hedgeRatioPct.divide(BigDecimal.valueOf(100), 6, RoundingMode.HALF_UP)).max(BigDecimal.ZERO);

        // Exposure-conditioned FX translation & transaction impact (never claims profit moves without exposure!)
        BigDecimal exposedRev = baseRevenue.multiply(revSharePct.divide(BigDecimal.valueOf(100), 6, RoundingMode.HALF_UP));
        BigDecimal exposedCosts = baseCosts.multiply(costSharePct.divide(BigDecimal.valueOf(100), 6, RoundingMode.HALF_UP));

        BigDecimal revImpact = exposedRev.multiply(shockFactor, MathContext.DECIMAL128).multiply(unhedgedFactor, MathContext.DECIMAL128);
        BigDecimal costImpact = exposedCosts.multiply(shockFactor, MathContext.DECIMAL128).multiply(unhedgedFactor, MathContext.DECIMAL128);
        BigDecimal operatingProfitImpact = revImpact.subtract(costImpact);

        // Receivables & payables conversion impact (converted to reporting currency via live FX rate)
        ExchangeRateService.FxRateResult fx = exchangeRateService.getExchangeRate(baseCurrency, reportingCurrency, null);
        BigDecimal recInReporting = receivablesAmt.multiply(fx.rate(), MathContext.DECIMAL128);
        BigDecimal payInReporting = payablesAmt.multiply(fx.rate(), MathContext.DECIMAL128);

        BigDecimal unrealizedRecGainLoss = recInReporting.multiply(shockFactor, MathContext.DECIMAL128).multiply(unhedgedFactor, MathContext.DECIMAL128);
        BigDecimal unrealizedPayGainLoss = payInReporting.multiply(shockFactor.negate(), MathContext.DECIMAL128).multiply(unhedgedFactor, MathContext.DECIMAL128);
        BigDecimal unrealizedTotal = unrealizedRecGainLoss.add(unrealizedPayGainLoss);

        // Include existing realized transaction FX gain/loss for distinction
        BigDecimal realizedTotal = transactionRepository.findByBusiness_IdOrderByTransactionDateDescCreatedAtDesc(businessId)
                .stream()
                .filter(t -> Boolean.TRUE.equals(t.getIsSettled()))
                .map(InternationalTransaction::getRealizedFxGainLoss)
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal cashFlowImpact = operatingProfitImpact.multiply(BigDecimal.valueOf(0.85), MathContext.DECIMAL128).add(unrealizedTotal);

        String explanation = String.format(
                "%s/%s shock of %s%% applied with %.1f%% revenue exposure, %.1f%% supplier cost exposure, and %.1f%% hedge ratio. "
                        + "Revenue translation impact: %s %s; Supplier cost shift: %s %s; Net exposure-weighted operating profit impact: %s %s. "
                        + "Unrealized balance-sheet FX impact on open receivables/payables: %s %s (distinct from %s %s realized settled FX P&L).",
                baseCurrency, quoteCurrency, shockPct, revSharePct.doubleValue(), costSharePct.doubleValue(), hedgeRatioPct.doubleValue(),
                reportingCurrency, exchangeRateService.roundForCurrency(revImpact, reportingCurrency),
                reportingCurrency, exchangeRateService.roundForCurrency(costImpact, reportingCurrency),
                reportingCurrency, exchangeRateService.roundForCurrency(operatingProfitImpact, reportingCurrency),
                reportingCurrency, exchangeRateService.roundForCurrency(unrealizedTotal, reportingCurrency),
                reportingCurrency, exchangeRateService.roundForCurrency(realizedTotal, reportingCurrency)
        );

        CurrencyRiskScenario sc = new CurrencyRiskScenario();
        sc.setBusiness(biz);
        sc.setScenarioName(strOr(req.get("scenarioName"), baseCurrency + "/" + quoteCurrency + " (" + shockPct + "%) FX Shock"));
        sc.setBaseCurrency(baseCurrency);
        sc.setQuoteCurrency(quoteCurrency);
        sc.setShockPercent(shockPct);
        sc.setRevenueExposureSharePercent(revSharePct);
        sc.setSupplierCostExposureSharePercent(costSharePct);
        sc.setReceivablesExposureAmount(receivablesAmt);
        sc.setPayablesExposureAmount(payablesAmt);
        sc.setEstimatedRevenueImpact(exchangeRateService.roundForCurrency(revImpact, reportingCurrency));
        sc.setEstimatedProfitImpact(exchangeRateService.roundForCurrency(operatingProfitImpact, reportingCurrency));
        sc.setEstimatedCashFlowImpact(exchangeRateService.roundForCurrency(cashFlowImpact, reportingCurrency));
        sc.setUnrealizedFxImpact(exchangeRateService.roundForCurrency(unrealizedTotal, reportingCurrency));
        sc.setRealizedFxImpact(exchangeRateService.roundForCurrency(realizedTotal, reportingCurrency));
        sc.setReportingCurrency(reportingCurrency);
        sc.setExplanation(explanation);

        CurrencyRiskScenario saved = riskScenarioRepository.save(sc);
        Map<String, Object> resp = toRiskScenarioMap(saved);
        resp.put("fx_rate_used", fx.rate());
        resp.put("fx_rate_provider", fx.provider());
        resp.put("fx_rate_date", fx.rateDate().toString());
        return resp;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getCurrencyRiskScenarios(Long businessId) {
        getBusinessOrThrow(businessId);
        return riskScenarioRepository.findByBusiness_IdOrderByCreatedAtDesc(businessId)
                .stream().map(this::toRiskScenarioMap).toList();
    }

    // -------------------------------------------------------------------------
    // 6. Global Financial Reports (Management Reporting)
    // -------------------------------------------------------------------------
    @Transactional(readOnly = true)
    public Map<String, Object> getGlobalReports(Long businessId) {
        Business biz = getBusinessOrThrow(businessId);
        String reportingCurrency = effectiveReportingCurrency(biz);

        List<InternationalTransaction> txs = transactionRepository.findByBusiness_IdOrderByTransactionDateDescCreatedAtDesc(businessId);
        List<MarketRevenue> markets = marketRevenueRepository.findByBusiness_IdOrderByRecordedAtDesc(businessId);
        List<ForeignExchangeExposure> exposures = exposureRepository.findByBusiness_IdOrderByUpdatedAtDesc(businessId);

        Map<String, Map<String, BigDecimal>> currencyIncome = new LinkedHashMap<>();
        BigDecimal totalRealizedFx = BigDecimal.ZERO;
        BigDecimal totalUnrealizedFx = BigDecimal.ZERO;
        BigDecimal totalConsRev = BigDecimal.ZERO;
        BigDecimal totalConsExp = BigDecimal.ZERO;

        for (InternationalTransaction tx : txs) {
            boolean isRev = "REVENUE".equals(tx.getTransactionType()) || "CUSTOMER_RECEIVABLE".equals(tx.getTransactionType());
            currencyIncome.computeIfAbsent(tx.getOriginalCurrency(), k -> {
                Map<String, BigDecimal> m = new LinkedHashMap<>();
                m.put("original_revenue", BigDecimal.ZERO);
                m.put("original_expenses", BigDecimal.ZERO);
                m.put("consolidated_revenue", BigDecimal.ZERO);
                m.put("consolidated_expenses", BigDecimal.ZERO);
                return m;
            });
            Map<String, BigDecimal> bucket = currencyIncome.get(tx.getOriginalCurrency());
            if (isRev) {
                bucket.put("original_revenue", bucket.get("original_revenue").add(tx.getOriginalAmount()));
                bucket.put("consolidated_revenue", bucket.get("consolidated_revenue").add(tx.getConvertedReportingAmount()));
                totalConsRev = totalConsRev.add(tx.getConvertedReportingAmount());
            } else {
                bucket.put("original_expenses", bucket.get("original_expenses").add(tx.getOriginalAmount()));
                bucket.put("consolidated_expenses", bucket.get("consolidated_expenses").add(tx.getConvertedReportingAmount()));
                totalConsExp = totalConsExp.add(tx.getConvertedReportingAmount());
            }
            if (tx.getRealizedFxGainLoss() != null) totalRealizedFx = totalRealizedFx.add(tx.getRealizedFxGainLoss());
            if (tx.getUnrealizedFxGainLoss() != null) totalUnrealizedFx = totalUnrealizedFx.add(tx.getUnrealizedFxGainLoss());
        }

        for (MarketRevenue m : markets) {
            currencyIncome.computeIfAbsent(m.getCurrencyCode(), k -> {
                Map<String, BigDecimal> b = new LinkedHashMap<>();
                b.put("original_revenue", BigDecimal.ZERO);
                b.put("original_expenses", BigDecimal.ZERO);
                b.put("consolidated_revenue", BigDecimal.ZERO);
                b.put("consolidated_expenses", BigDecimal.ZERO);
                return b;
            });
            Map<String, BigDecimal> bucket = currencyIncome.get(m.getCurrencyCode());
            bucket.put("original_revenue", bucket.get("original_revenue").add(m.getOriginalRevenue()));
            bucket.put("original_expenses", bucket.get("original_expenses").add(m.getOriginalExpenses()));
            bucket.put("consolidated_revenue", bucket.get("consolidated_revenue").add(m.getConsolidatedRevenue()));
            bucket.put("consolidated_expenses", bucket.get("consolidated_expenses").add(m.getConsolidatedExpenses()));
            totalConsRev = totalConsRev.add(m.getConsolidatedRevenue());
            totalConsExp = totalConsExp.add(m.getConsolidatedExpenses());
        }

        for (ForeignExchangeExposure e : exposures) {
            totalRealizedFx = totalRealizedFx.add(e.getRealizedGainLoss());
            totalUnrealizedFx = totalUnrealizedFx.add(e.getUnrealizedGainLoss());
        }

        Map<String, Object> report = new LinkedHashMap<>();
        report.put("business_id", businessId);
        report.put("business_name", biz.getBusinessName());
        report.put("reporting_currency", reportingCurrency);
        report.put("report_classification", "MANAGEMENT_REPORTING_NON_STATUTORY");
        report.put("accounting_policy", biz.getAccountingPolicy());
        report.put("fx_translation_method", biz.getFxTranslationMethod());
        report.put("compliance_disclaimer",
                "Management financial intelligence report only. Not a legally audited statutory financial statement or local tax filing.");
        report.put("consolidated_summary", Map.of(
                "total_revenue", exchangeRateService.roundForCurrency(totalConsRev, reportingCurrency),
                "total_expenses", exchangeRateService.roundForCurrency(totalConsExp, reportingCurrency),
                "operating_profit", exchangeRateService.roundForCurrency(totalConsRev.subtract(totalConsExp), reportingCurrency),
                "realized_fx_gain_loss", exchangeRateService.roundForCurrency(totalRealizedFx, reportingCurrency),
                "unrealized_fx_gain_loss", exchangeRateService.roundForCurrency(totalUnrealizedFx, reportingCurrency)
        ));
        report.put("currency_wise_income_statement", currencyIncome);
        report.put("country_profitability", markets.stream().map(this::toMarketMap).toList());
        report.put("historical_exchange_rates", exchangeRateService.getRecentRateHistory());
        return report;
    }

    private Business getBusinessOrThrow(Long businessId) {
        return businessRepository.findById(businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Business not found with id: " + businessId));
    }

    private String effectiveReportingCurrency(Business biz) {
        if (biz.getReportingCurrency() != null && !biz.getReportingCurrency().isBlank()) {
            return biz.getReportingCurrency().toUpperCase(Locale.ROOT);
        }
        if (biz.getPrimaryOperatingCurrency() != null && !biz.getPrimaryOperatingCurrency().isBlank()) {
            return biz.getPrimaryOperatingCurrency().toUpperCase(Locale.ROOT);
        }
        return "INR";
    }

    private Map<String, Object> toTxMap(InternationalTransaction t) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", t.getId());
        m.put("transaction_reference", t.getTransactionReference());
        m.put("country", t.getCountry());
        m.put("market_region", t.getMarketRegion());
        m.put("transaction_type", t.getTransactionType());
        m.put("original_amount", t.getOriginalAmount());
        m.put("original_currency", t.getOriginalCurrency());
        m.put("settlement_amount", t.getSettlementAmount());
        m.put("settlement_currency", t.getSettlementCurrency());
        m.put("converted_reporting_amount", t.getConvertedReportingAmount());
        m.put("reporting_currency", t.getReportingCurrency());
        m.put("exchange_rate", t.getExchangeRate());
        m.put("exchange_rate_date", t.getExchangeRateDate().toString());
        m.put("exchange_rate_provider", t.getExchangeRateProvider());
        m.put("settlement_exchange_rate", t.getSettlementExchangeRate());
        m.put("realized_fx_gain_loss", t.getRealizedFxGainLoss());
        m.put("unrealized_fx_gain_loss", t.getUnrealizedFxGainLoss());
        m.put("is_settled", t.getIsSettled());
        m.put("transaction_date", t.getTransactionDate().toString());
        m.put("notes", t.getNotes());
        return m;
    }

    private Map<String, Object> toMarketMap(MarketRevenue mr) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", mr.getId());
        m.put("country", mr.getCountry());
        m.put("market_type", mr.getMarketType());
        m.put("period_label", mr.getPeriodLabel());
        m.put("currency_code", mr.getCurrencyCode());
        m.put("original_revenue", mr.getOriginalRevenue());
        m.put("original_expenses", mr.getOriginalExpenses());
        m.put("original_profit", mr.getOriginalRevenue().subtract(mr.getOriginalExpenses()));
        m.put("consolidated_revenue", mr.getConsolidatedRevenue());
        m.put("consolidated_expenses", mr.getConsolidatedExpenses());
        m.put("consolidated_profit", mr.getConsolidatedRevenue().subtract(mr.getConsolidatedExpenses()));
        m.put("reporting_currency", mr.getReportingCurrency());
        m.put("exchange_rate", mr.getExchangeRate());
        m.put("exchange_rate_date", mr.getExchangeRateDate().toString());
        m.put("exchange_rate_provider", mr.getExchangeRateProvider());
        m.put("customer_count", mr.getCustomerCount());
        m.put("customer_acquisition_cost", mr.getCustomerAcquisitionCost());
        m.put("growth_percent", mr.getGrowthPercent());
        return m;
    }

    private Map<String, Object> toTargetMap(GlobalRevenueTarget t) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", t.getId());
        m.put("country", t.getCountry());
        m.put("period_type", t.getPeriodType());
        m.put("period_label", t.getPeriodLabel());
        m.put("target_currency", t.getTargetCurrency());
        m.put("target_amount", t.getTargetAmount());
        m.put("actual_amount", t.getActualAmount());
        m.put("reporting_currency", t.getReportingCurrency());
        m.put("consolidated_target_amount", t.getConsolidatedTargetAmount());
        m.put("consolidated_actual_amount", t.getConsolidatedActualAmount());
        m.put("achievement_percent", t.getAchievementPercent());
        m.put("exchange_rate_used", t.getExchangeRateUsed());
        m.put("exchange_rate_date", t.getExchangeRateDate().toString());
        return m;
    }

    private Map<String, Object> toExposureMap(ForeignExchangeExposure e) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", e.getId());
        m.put("exposure_type", e.getExposureType());
        m.put("counterparty_country", e.getCounterpartyCountry());
        m.put("exposure_currency", e.getExposureCurrency());
        m.put("reporting_currency", e.getReportingCurrency());
        m.put("notional_amount", e.getNotionalAmount());
        m.put("booked_rate", e.getBookedRate());
        m.put("current_rate", e.getCurrentRate());
        m.put("settlement_status", e.getSettlementStatus());
        m.put("unrealized_gain_loss", e.getUnrealizedGainLoss());
        m.put("realized_gain_loss", e.getRealizedGainLoss());
        m.put("hedge_ratio_percent", e.getHedgeRatioPercent());
        m.put("maturity_date", e.getMaturityDate() != null ? e.getMaturityDate().toString() : null);
        return m;
    }

    private Map<String, Object> toRiskScenarioMap(CurrencyRiskScenario s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", s.getId());
        m.put("scenario_name", s.getScenarioName());
        m.put("base_currency", s.getBaseCurrency());
        m.put("quote_currency", s.getQuoteCurrency());
        m.put("shock_percent", s.getShockPercent());
        m.put("revenue_exposure_share_percent", s.getRevenueExposureSharePercent());
        m.put("supplier_cost_exposure_share_percent", s.getSupplierCostExposureSharePercent());
        m.put("receivables_exposure_amount", s.getReceivablesExposureAmount());
        m.put("payables_exposure_amount", s.getPayablesExposureAmount());
        m.put("estimated_revenue_impact", s.getEstimatedRevenueImpact());
        m.put("estimated_profit_impact", s.getEstimatedProfitImpact());
        m.put("estimated_cash_flow_impact", s.getEstimatedCashFlowImpact());
        m.put("unrealized_fx_impact", s.getUnrealizedFxImpact());
        m.put("realized_fx_impact", s.getRealizedFxImpact());
        m.put("reporting_currency", s.getReportingCurrency());
        m.put("explanation", s.getExplanation());
        m.put("created_at", s.getCreatedAt() != null ? s.getCreatedAt().toString() : null);
        return m;
    }

    private String strOr(Object v, String fallback) {
        if (v == null) return fallback != null ? fallback : "";
        String s = String.valueOf(v).trim();
        return s.isEmpty() ? (fallback != null ? fallback : "") : s;
    }

    private BigDecimal toBigDecimal(Object v) {
        if (v instanceof BigDecimal bd) return bd;
        if (v instanceof Number n) return BigDecimal.valueOf(n.doubleValue());
        if (v != null) {
            try { return new BigDecimal(String.valueOf(v).trim()); } catch (Exception ignored) {}
        }
        return BigDecimal.ZERO;
    }
}
