package com.twiniq.service;

import com.twiniq.entity.*;
import com.twiniq.exception.ResourceNotFoundException;
import com.twiniq.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.*;

@Service
public class DecisionMemoryService {

    private final DecisionMemoryRepository decisionMemoryRepository;
    private final BusinessRepository businessRepository;
    private final BusinessDNARepository businessDNARepository;
    private final ActualOutcomeRepository actualOutcomeRepository;
    private final MlEngineClientService mlEngineClientService;

    @org.springframework.beans.factory.annotation.Autowired
    public DecisionMemoryService(DecisionMemoryRepository decisionMemoryRepository,
                                 BusinessRepository businessRepository,
                                 BusinessDNARepository businessDNARepository,
                                 ActualOutcomeRepository actualOutcomeRepository,
                                 MlEngineClientService mlEngineClientService) {
        this.decisionMemoryRepository = decisionMemoryRepository;
        this.businessRepository = businessRepository;
        this.businessDNARepository = businessDNARepository;
        this.actualOutcomeRepository = actualOutcomeRepository;
        this.mlEngineClientService = mlEngineClientService;
    }

    @Transactional
    public void syncAndEnsureMemory(Long businessId) {
        Business business = businessRepository.findById(businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Business not found with id: " + businessId));

        List<ActualOutcome> outcomes = actualOutcomeRepository.findByBusiness_IdOrderByCreatedAtDesc(businessId);
        for (ActualOutcome outcome : outcomes) {
            if (!decisionMemoryRepository.existsByActualOutcomeId(outcome.getId())) {
                recordFromOutcomeInternal(business, outcome);
            }
        }

        List<DecisionMemory> current = decisionMemoryRepository.findByBusiness_IdOrderByRecordedAtDesc(businessId);
        boolean hasPriceHistory = current.stream().anyMatch(r -> "PRICE_CHANGE".equalsIgnoreCase(r.getScenarioType()));
        if (current.isEmpty() || !hasPriceHistory) {
            seedOrganizationalPrecedents(business);
        }
    }

    @Transactional
    public DecisionMemory recordFromOutcome(ActualOutcome outcome) {
        if (outcome == null || outcome.getBusiness() == null) {
            return null;
        }
        if (decisionMemoryRepository.existsByActualOutcomeId(outcome.getId())) {
            return null;
        }
        return recordFromOutcomeInternal(outcome.getBusiness(), outcome);
    }

    private DecisionMemory recordFromOutcomeInternal(Business business, ActualOutcome outcome) {
        Scenario sc = outcome.getScenario();
        Decision dec = outcome.getDecision();
        TwinSnapshot snap = sc != null ? sc.getTwinSnapshot() : null;
        Simulation sim = dec != null ? dec.getSimulation() : null;

        BigDecimal baseRev = (snap != null && snap.getRevenue() != null) ? snap.getRevenue() : BigDecimal.valueOf(1000000);
        BigDecimal baseMargin = (snap != null && snap.getProfitMargin() != null) ? snap.getProfitMargin() : BigDecimal.valueOf(18);
        BigDecimal baseRet = (snap != null && snap.getCustomerRetention() != null) ? snap.getCustomerRetention() : BigDecimal.valueOf(82);
        BigDecimal baseCac = (snap != null && snap.getCustomerAcquisitionCost() != null) ? snap.getCustomerAcquisitionCost() : BigDecimal.valueOf(600);
        BigDecimal baseEff = (snap != null && snap.getOperationalEfficiency() != null) ? snap.getOperationalEfficiency() : BigDecimal.valueOf(75);
        BigDecimal baseRisk = (snap != null && snap.getRiskLevel() != null) ? snap.getRiskLevel() : BigDecimal.valueOf(28);

        BigDecimal actRev = outcome.getActualRevenue() != null ? outcome.getActualRevenue() : baseRev;
        BigDecimal actMargin = outcome.getActualProfitMargin() != null ? outcome.getActualProfitMargin() : baseMargin;
        BigDecimal actRet = outcome.getActualCustomerRetention() != null ? outcome.getActualCustomerRetention() : baseRet;
        BigDecimal actCac = outcome.getActualCustomerAcquisitionCost() != null ? outcome.getActualCustomerAcquisitionCost() : baseCac;

        BigDecimal revDeltaPct = pctDelta(baseRev, actRev);
        BigDecimal marginDeltaPts = actMargin.subtract(baseMargin).setScale(2, RoundingMode.HALF_UP);
        BigDecimal retDeltaPts = actRet.subtract(baseRet).setScale(2, RoundingMode.HALF_UP);
        BigDecimal cacDeltaPct = pctDelta(baseCac, actCac);

        double pChg = sc != null && sc.getPriceChangePercent() != null ? sc.getPriceChangePercent().doubleValue() : 0.0;
        double mChg = sc != null && sc.getMarketingSpendChangePercent() != null ? sc.getMarketingSpendChangePercent().doubleValue() : 0.0;
        double sChg = sc != null && sc.getSupplierCostChangePercent() != null ? sc.getSupplierCostChangePercent().doubleValue() : 0.0;
        double dChg = sc != null && sc.getDemandChangePercent() != null ? sc.getDemandChangePercent().doubleValue() : 0.0;

        String status;
        if (revDeltaPct.doubleValue() >= 1.5 && marginDeltaPts.doubleValue() >= -0.5 && retDeltaPts.doubleValue() >= -1.0) {
            status = "SUCCESS";
        } else if (revDeltaPct.doubleValue() < -1.0 || marginDeltaPts.doubleValue() < -1.5 || retDeltaPts.doubleValue() < -2.0) {
            status = "UNSUCCESSFUL";
        } else {
            status = "PARTIAL_SUCCESS";
        }

        String scType = sc != null ? sc.getScenarioType().name() : "MULTI_LEVER";
        String title = switch (scType) {
            case "PRICE_CHANGE" -> String.format("Pricing Adjustment (%.1f%%)", pChg);
            case "MARKETING_CHANGE" -> String.format("Marketing Investment (%.1f%%)", mChg);
            case "SUPPLIER_COST_CHANGE" -> String.format("Supplier Cost Shift (%.1f%%)", sChg);
            case "DEMAND_SHOCK" -> String.format("Demand Shock Response (%.1f%%)", dChg);
            default -> "Strategic Decision Execution";
        };

        String pattern = classifyBehaviourPattern(scType, pChg, mChg, sChg, retDeltaPts.doubleValue(), marginDeltaPts.doubleValue(), status);
        String lesson = buildAutoLesson(scType, pChg, mChg, revDeltaPct.doubleValue(), marginDeltaPts.doubleValue(), retDeltaPts.doubleValue(), outcome.getNotes());
        String adj = buildRecommendedAdjustment(scType, pChg, mChg, status, retDeltaPts.doubleValue());

        DecisionMemory mem = new DecisionMemory();
        mem.setBusiness(business);
        mem.setScenarioId(sc != null ? sc.getId() : null);
        mem.setSimulationId(sim != null ? sim.getId() : null);
        mem.setDecisionId(dec != null ? dec.getId() : null);
        mem.setActualOutcomeId(outcome.getId());
        mem.setStrategyTitle(title);
        mem.setScenarioType(scType);
        mem.setBaselineRevenue(baseRev);
        mem.setBaselineProfitMargin(baseMargin);
        mem.setBaselineCustomerRetention(baseRet);
        mem.setBaselineCac(baseCac);
        mem.setBaselineEfficiency(baseEff);
        mem.setBaselineRisk(baseRisk);
        mem.setPriceChangePercent(BigDecimal.valueOf(pChg).setScale(2, RoundingMode.HALF_UP));
        mem.setMarketingSpendChangePercent(BigDecimal.valueOf(mChg).setScale(2, RoundingMode.HALF_UP));
        mem.setSupplierCostChangePercent(BigDecimal.valueOf(sChg).setScale(2, RoundingMode.HALF_UP));
        mem.setDemandChangePercent(BigDecimal.valueOf(dChg).setScale(2, RoundingMode.HALF_UP));
        mem.setActualRevenue(actRev);
        mem.setActualProfitMargin(actMargin);
        mem.setActualCustomerRetention(actRet);
        mem.setRevenueDeltaPercent(revDeltaPct);
        mem.setMarginDeltaPts(marginDeltaPts);
        mem.setRetentionDeltaPts(retDeltaPts);
        mem.setCacDeltaPercent(cacDeltaPct);
        mem.setOutcomeStatus(status);
        mem.setBehaviourPattern(pattern);
        mem.setLessonLearned(lesson);
        mem.setRecommendedAdjustment(adj);
        mem.setRecordedAt(outcome.getRealizedAt() != null ? outcome.getRealizedAt() : LocalDateTime.now());

        return decisionMemoryRepository.save(mem);
    }

    private void seedOrganizationalPrecedents(Business business) {
        BusinessDNA dna = businessDNARepository.findByBusiness_Id(business.getId()).orElse(null);
        double baseRev = (dna != null && dna.getRevenue() != null) ? dna.getRevenue().doubleValue() : 2000000.0;
        double baseMargin = (dna != null && dna.getProfitMargin() != null) ? dna.getProfitMargin().doubleValue() : 20.0;
        double baseRet = (dna != null && dna.getCustomerRetention() != null) ? dna.getCustomerRetention().doubleValue() : 84.0;
        double baseCac = (dna != null && dna.getCustomerAcquisitionCost() != null) ? dna.getCustomerAcquisitionCost().doubleValue() : 750.0;
        double baseEff = (dna != null && dna.getOperationalEfficiency() != null) ? dna.getOperationalEfficiency().doubleValue() : 78.0;
        double baseRisk = (dna != null && dna.getRiskLevel() != null) ? dna.getRiskLevel().doubleValue() : 28.0;

        LocalDateTime now = LocalDateTime.now();

        List<DecisionMemory> seeds = List.of(
                createSeed(
                        business, "Across-the-Board +16% Price Increase", "PRICE_CHANGE",
                        baseRev, baseMargin, baseRet, baseCac, baseEff, baseRisk,
                        16.0, 0.0, 0.0, 0.0,
                        baseRev * 0.985, baseMargin + 1.2, baseRet - 4.8,
                        -1.5, 1.2, -4.8, 3.0,
                        "UNSUCCESSFUL", "Price-Induced Retention Erosion",
                        "Organization experienced significant customer churn (-4.8 pts retention) after applying a broad +16% price hike without tier segmentation.",
                        "Consider a smaller increase (+5% to +8%) or a segmented pricing strategy targeting premium cohorts.",
                        now.minusDays(140)
                ),
                createSeed(
                        business, "Segmented +7% Enterprise Tier Repricing", "PRICE_CHANGE",
                        baseRev * 0.96, baseMargin - 0.5, baseRet + 0.5, baseCac, baseEff, baseRisk - 2.0,
                        7.0, 0.0, 0.0, 0.0,
                        baseRev * 1.038, baseMargin + 2.1, baseRet + 0.3,
                        8.1, 2.6, -0.2, -1.5,
                        "SUCCESS", "Controlled Pricing Margin Expansion",
                        "Moderate +7% segmented pricing on value-added tiers expanded profit margin by +2.6 pts while keeping retention intact.",
                        "Pair moderate price adjustments with loyalty renewals or feature bundling.",
                        now.minusDays(95)
                ),
                createSeed(
                        business, "Aggressive +45% Paid Acquisition Surge", "MARKETING_CHANGE",
                        baseRev * 0.92, baseMargin + 0.8, baseRet, baseCac * 0.95, baseEff, baseRisk + 2.0,
                        0.0, 45.0, 0.0, 0.0,
                        baseRev * 1.045, baseMargin - 2.9, baseRet - 0.5,
                        13.6, -3.7, -0.5, 22.5,
                        "UNSUCCESSFUL", "CAC-Inflated Scaling",
                        "Rapid +45% marketing spend spike drove top-line revenue (+13.6%) but inflated CAC by +22.5% and compressed EBITDA margin by -3.7 pts.",
                        "Phase marketing expansion in +15% to +20% increments and monitor CAC payback weekly.",
                        now.minusDays(60)
                ),
                createSeed(
                        business, "Phased +20% Omnichannel Campaign", "MARKETING_CHANGE",
                        baseRev, baseMargin, baseRet, baseCac, baseEff, baseRisk,
                        0.0, 20.0, 0.0, 0.0,
                        baseRev * 1.095, baseMargin + 0.6, baseRet + 1.4,
                        9.5, 0.6, 1.4, -6.5,
                        "SUCCESS", "Balanced Acquisition Growth",
                        "Disciplined +20% marketing budget focused on retention-friendly referral channels raised revenue +9.5% and reduced blended CAC.",
                        "Maintain balanced channel mix and prioritize high-LTV customer cohorts.",
                        now.minusDays(30)
                )
        );
        decisionMemoryRepository.saveAll(seeds);
    }

    private DecisionMemory createSeed(
            Business business, String title, String scenarioType,
            double bRev, double bMar, double bRet, double bCac, double bEff, double bRisk,
            double pChg, double mChg, double sChg, double dChg,
            double aRev, double aMar, double aRet,
            double revDelta, double marDelta, double retDelta, double cacDelta,
            String status, String pattern, String lesson, String adjustment, LocalDateTime recordedAt
    ) {
        DecisionMemory m = new DecisionMemory();
        m.setBusiness(business);
        m.setStrategyTitle(title);
        m.setScenarioType(scenarioType);
        m.setBaselineRevenue(bd(bRev));
        m.setBaselineProfitMargin(bd(bMar));
        m.setBaselineCustomerRetention(bd(bRet));
        m.setBaselineCac(bd(bCac));
        m.setBaselineEfficiency(bd(bEff));
        m.setBaselineRisk(bd(bRisk));
        m.setPriceChangePercent(bd(pChg));
        m.setMarketingSpendChangePercent(bd(mChg));
        m.setSupplierCostChangePercent(bd(sChg));
        m.setDemandChangePercent(bd(dChg));
        m.setActualRevenue(bd(aRev));
        m.setActualProfitMargin(bd(aMar));
        m.setActualCustomerRetention(bd(aRet));
        m.setRevenueDeltaPercent(bd(revDelta));
        m.setMarginDeltaPts(bd(marDelta));
        m.setRetentionDeltaPts(bd(retDelta));
        m.setCacDeltaPercent(bd(cacDelta));
        m.setOutcomeStatus(status);
        m.setBehaviourPattern(pattern);
        m.setLessonLearned(lesson);
        m.setRecommendedAdjustment(adjustment);
        m.setRecordedAt(recordedAt);
        return m;
    }

    @Transactional
    public Map<String, Object> getMemoryOverview(Long businessId) {
        syncAndEnsureMemory(businessId);
        List<DecisionMemory> records = decisionMemoryRepository.findByBusiness_IdOrderByRecordedAtDesc(businessId);
        List<Map<String, Object>> serialized = records.stream().map(this::toMap).toList();

        long total = records.size();
        long successes = records.stream().filter(r -> "SUCCESS".equalsIgnoreCase(r.getOutcomeStatus())).count();
        long failures = records.stream().filter(r -> "UNSUCCESSFUL".equalsIgnoreCase(r.getOutcomeStatus())).count();
        double successRate = total > 0 ? Math.round((successes * 1000.0) / total) / 10.0 : 0.0;

        List<Map<String, Object>> patterns = minePatternsJava(records);

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("total_records", total);
        summary.put("successful_count", successes);
        summary.put("unsuccessful_count", failures);
        summary.put("partial_count", total - successes - failures);
        summary.put("success_rate_percent", successRate);

        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("summary", summary);
        resp.put("records", serialized);
        resp.put("behaviour_patterns", patterns);
        return resp;
    }

    @Transactional
    public Map<String, Object> retrieveSimilarDecisions(Long businessId, Map<String, Object> query) {
        syncAndEnsureMemory(businessId);
        Business business = businessRepository.findById(businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Business not found with id: " + businessId));
        BusinessDNA dna = businessDNARepository.findByBusiness_Id(businessId).orElse(null);
        List<DecisionMemory> records = decisionMemoryRepository.findByBusiness_IdOrderByRecordedAtDesc(businessId);

        double baseRev = (dna != null && dna.getRevenue() != null) ? dna.getRevenue().doubleValue() : 1500000.0;
        double baseMar = (dna != null && dna.getProfitMargin() != null) ? dna.getProfitMargin().doubleValue() : 18.0;
        double baseRet = (dna != null && dna.getCustomerRetention() != null) ? dna.getCustomerRetention().doubleValue() : 82.0;
        double baseCac = (dna != null && dna.getCustomerAcquisitionCost() != null) ? dna.getCustomerAcquisitionCost().doubleValue() : 650.0;
        double baseEff = (dna != null && dna.getOperationalEfficiency() != null) ? dna.getOperationalEfficiency().doubleValue() : 75.0;
        double baseRisk = (dna != null && dna.getRiskLevel() != null) ? dna.getRiskLevel().doubleValue() : 28.0;

        String scenarioType = query != null && query.get("scenarioType") != null
                ? String.valueOf(query.get("scenarioType"))
                : (query != null && query.get("scenario_type") != null ? String.valueOf(query.get("scenario_type")) : "MULTI_LEVER");
        double priceChg = toDouble(query != null ? (query.containsKey("priceChangePercent") ? query.get("priceChangePercent") : query.get("price_change_pct")) : 0.0);
        double mktChg = toDouble(query != null ? (query.containsKey("marketingSpendChangePercent") ? query.get("marketingSpendChangePercent") : query.get("marketing_spend_change_pct")) : 0.0);
        double supChg = toDouble(query != null ? (query.containsKey("supplierCostChangePercent") ? query.get("supplierCostChangePercent") : query.get("supplier_cost_change_pct")) : 0.0);
        double demChg = toDouble(query != null ? (query.containsKey("demandChangePercent") ? query.get("demandChangePercent") : query.get("demand_change_pct")) : 0.0);

        if (mlEngineClientService != null) {
            Map<String, Object> mlPayload = new LinkedHashMap<>();
            mlPayload.put("industry", business.getIndustry() != null ? business.getIndustry() : "General Enterprise");
            mlPayload.put("scenario_type", scenarioType);
            mlPayload.put("baseline_revenue", baseRev);
            mlPayload.put("baseline_profit_margin", baseMar);
            mlPayload.put("baseline_customer_retention", baseRet);
            mlPayload.put("baseline_cac", baseCac);
            mlPayload.put("baseline_efficiency", baseEff);
            mlPayload.put("baseline_risk", baseRisk);
            mlPayload.put("price_change_pct", priceChg);
            mlPayload.put("marketing_spend_change_pct", mktChg);
            mlPayload.put("supplier_cost_change_pct", supChg);
            mlPayload.put("demand_change_pct", demChg);
            mlPayload.put("top_k", 4);
            mlPayload.put("history_records", records.stream().map(this::toMap).toList());

            var mlRes = mlEngineClientService.retrieveDecisionMemory(mlPayload);
            if (mlRes.isPresent()) {
                return mlRes.get();
            }
        }

        return fallbackRetrieve(records, scenarioType, priceChg, mktChg, supChg, demChg);
    }

    @Transactional
    public Map<String, Object> recordCustomMemory(Long businessId, Map<String, Object> req) {
        Business business = businessRepository.findById(businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Business not found with id: " + businessId));
        BusinessDNA dna = businessDNARepository.findByBusiness_Id(businessId).orElse(null);

        DecisionMemory m = new DecisionMemory();
        m.setBusiness(business);
        m.setStrategyTitle(req.get("strategyTitle") != null ? String.valueOf(req.get("strategyTitle")) : "Manual Strategic Precedent");
        m.setScenarioType(req.get("scenarioType") != null ? String.valueOf(req.get("scenarioType")) : "PRICE_CHANGE");

        double bRev = dna != null && dna.getRevenue() != null ? dna.getRevenue().doubleValue() : 1500000.0;
        double bMar = dna != null && dna.getProfitMargin() != null ? dna.getProfitMargin().doubleValue() : 18.0;
        double bRet = dna != null && dna.getCustomerRetention() != null ? dna.getCustomerRetention().doubleValue() : 82.0;
        double bCac = dna != null && dna.getCustomerAcquisitionCost() != null ? dna.getCustomerAcquisitionCost().doubleValue() : 650.0;

        m.setBaselineRevenue(bd(bRev));
        m.setBaselineProfitMargin(bd(bMar));
        m.setBaselineCustomerRetention(bd(bRet));
        m.setBaselineCac(bd(bCac));
        m.setBaselineEfficiency(dna != null && dna.getOperationalEfficiency() != null ? dna.getOperationalEfficiency() : bd(75.0));
        m.setBaselineRisk(dna != null && dna.getRiskLevel() != null ? dna.getRiskLevel() : bd(28.0));

        double pChg = toDouble(req.get("priceChangePercent"));
        double mChg = toDouble(req.get("marketingSpendChangePercent"));
        double sChg = toDouble(req.get("supplierCostChangePercent"));
        double dChg = toDouble(req.get("demandChangePercent"));
        double revDelta = toDouble(req.get("revenueDeltaPercent"));
        double marDelta = toDouble(req.get("marginDeltaPts"));
        double retDelta = toDouble(req.get("retentionDeltaPts"));
        double cacDelta = toDouble(req.get("cacDeltaPercent"));

        m.setPriceChangePercent(bd(pChg));
        m.setMarketingSpendChangePercent(bd(mChg));
        m.setSupplierCostChangePercent(bd(sChg));
        m.setDemandChangePercent(bd(dChg));
        m.setRevenueDeltaPercent(bd(revDelta));
        m.setMarginDeltaPts(bd(marDelta));
        m.setRetentionDeltaPts(bd(retDelta));
        m.setCacDeltaPercent(bd(cacDelta));
        m.setActualRevenue(bd(bRev * (1.0 + revDelta / 100.0)));
        m.setActualProfitMargin(bd(bMar + marDelta));
        m.setActualCustomerRetention(bd(bRet + retDelta));

        String status = req.get("outcomeStatus") != null ? String.valueOf(req.get("outcomeStatus")).toUpperCase() : "SUCCESS";
        m.setOutcomeStatus(status);
        m.setBehaviourPattern(classifyBehaviourPattern(m.getScenarioType(), pChg, mChg, sChg, retDelta, marDelta, status));
        m.setLessonLearned(req.get("lessonLearned") != null ? String.valueOf(req.get("lessonLearned")) : "Logged empirical strategic outcome.");
        m.setRecommendedAdjustment(req.get("recommendedAdjustment") != null ? String.valueOf(req.get("recommendedAdjustment")) : buildRecommendedAdjustment(m.getScenarioType(), pChg, mChg, status, retDelta));
        m.setRecordedAt(LocalDateTime.now());

        return toMap(decisionMemoryRepository.save(m));
    }

    private Map<String, Object> fallbackRetrieve(
            List<DecisionMemory> records, String scenarioType,
            double priceChg, double mktChg, double supChg, double demChg
    ) {
        List<Map<String, Object>> scored = new ArrayList<>();
        for (DecisionMemory r : records) {
            double dp = (priceChg - val(r.getPriceChangePercent())) * 1.4;
            double dm = (mktChg - val(r.getMarketingSpendChangePercent())) * 0.8;
            double ds = (supChg - val(r.getSupplierCostChangePercent())) * 1.2;
            double dd = (demChg - val(r.getDemandChangePercent())) * 1.0;
            double dist = Math.sqrt(dp * dp + dm * dm + ds * ds + dd * dd);
            double sim = 100.0 * Math.exp(-0.045 * dist);
            if (r.getScenarioType().equalsIgnoreCase(scenarioType) && !"MULTI_LEVER".equalsIgnoreCase(scenarioType)) {
                sim = Math.min(99.5, sim + 12.0);
            } else if (!"MULTI_LEVER".equalsIgnoreCase(scenarioType)) {
                sim *= 0.82;
            }
            sim = Math.round(Math.max(15.0, Math.min(99.5, sim)) * 10.0) / 10.0;
            Map<String, Object> item = toMap(r);
            item.put("similarity_score", sim);
            scored.add(item);
        }
        scored.sort((a, b) -> Double.compare(toDouble(b.get("similarity_score")), toDouble(a.get("similarity_score"))));
        List<Map<String, Object>> topMatches = scored.subList(0, Math.min(4, scored.size()));

        double avgRet = topMatches.stream().limit(2).mapToDouble(m -> toDouble(m.get("retention_delta_pts"))).average().orElse(0.0);
        double avgMar = topMatches.stream().limit(2).mapToDouble(m -> toDouble(m.get("margin_delta_pts"))).average().orElse(0.0);
        double avgRev = topMatches.stream().limit(2).mapToDouble(m -> toDouble(m.get("revenue_delta_percent"))).average().orElse(0.0);

        boolean hasRetentionDrop = topMatches.stream().limit(2)
                .anyMatch(m -> toDouble(m.get("retention_delta_pts")) < -1.5 && toDouble(m.get("price_change_pct")) >= 10.0);

        String severity = "INFO";
        String headline = "Historical Precedent Retrieved";
        String message = "Retrieved comparable organizational decisions.";
        String alt = "Monitor customer retention and margin KPIs closely.";

        if (priceChg >= 10.0 && (avgRet < -1.0 || hasRetentionDrop)) {
            severity = "WARNING";
            headline = "Historical Price-Increase Retention Risk Detected";
            message = String.format(
                    "Your organization previously experienced declining customer retention following a significant price increase (avg retention shift: %+.2f pts). Consider a smaller increase or a segmented pricing strategy.",
                    avgRet
            );
            alt = "Test a smaller +5% to +8% increase or apply segmented tier pricing.";
        } else if (!topMatches.isEmpty() && "UNSUCCESSFUL".equals(topMatches.get(0).get("outcome_status"))) {
            severity = "WARNING";
            headline = "Caution: Similar Strategy Previously Underperformed";
            message = String.valueOf(topMatches.get(0).get("lesson_learned"));
            alt = String.valueOf(topMatches.get(0).get("recommended_adjustment"));
        } else if (!topMatches.isEmpty() && "SUCCESS".equals(topMatches.get(0).get("outcome_status"))) {
            severity = "POSITIVE";
            headline = "Favorable Organizational Precedent";
            message = String.format(
                    "Similar past strategy '%s' achieved %+.2f%% revenue and %+.2f pts margin. %s",
                    topMatches.get(0).get("strategy_title"), avgRev, avgMar, topMatches.get(0).get("lesson_learned")
            );
            alt = String.valueOf(topMatches.get(0).get("recommended_adjustment"));
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("advisory_severity", severity);
        out.put("advisory_headline", headline);
        out.put("advisory_message", message);
        out.put("suggested_alternative", alt);
        out.put("similar_precedents", topMatches);
        out.put("behaviour_patterns", minePatternsJava(records));
        out.put("real_world_analogues", List.of());
        return out;
    }

    private List<Map<String, Object>> minePatternsJava(List<DecisionMemory> records) {
        List<Map<String, Object>> patterns = new ArrayList<>();
        addPattern(patterns, "HIGH_PRICE_ELASTICITY", "Pricing Sensitivity & Retention Response",
                records.stream().filter(r -> val(r.getPriceChangePercent()) >= 10.0).toList(),
                "Significant price increases (>= +10%) correlate with customer churn risk.");
        addPattern(patterns, "SEGMENTED_PRICING_GAIN", "Controlled Pricing Margin Expansion",
                records.stream().filter(r -> val(r.getPriceChangePercent()) >= 0.5 && val(r.getPriceChangePercent()) < 10.0).toList(),
                "Moderate price adjustments (< +10%) lift operating margin while preserving retention.");
        addPattern(patterns, "AGGRESSIVE_MARKETING_DIMINISHING_RETURNS", "Marketing Scaling & Margin Trade-Off",
                records.stream().filter(r -> val(r.getMarketingSpendChangePercent()) >= 30.0).toList(),
                "Aggressive marketing expansion (>= +30%) raises revenue but compresses margins via CAC inflation.");
        addPattern(patterns, "BALANCED_ACQUISITION_GROWTH", "Disciplined Customer Acquisition Growth",
                records.stream().filter(r -> val(r.getMarketingSpendChangePercent()) >= 0.5 && val(r.getMarketingSpendChangePercent()) < 30.0).toList(),
                "Phased marketing spend (+5% to +29%) drives sustainable growth.");
        return patterns;
    }

    private void addPattern(List<Map<String, Object>> list, String code, String title, List<DecisionMemory> subset, String interp) {
        if (subset.isEmpty()) return;
        long succ = subset.stream().filter(r -> "SUCCESS".equalsIgnoreCase(r.getOutcomeStatus())).count();
        double avgRev = subset.stream().mapToDouble(r -> val(r.getRevenueDeltaPercent())).average().orElse(0.0);
        double avgMar = subset.stream().mapToDouble(r -> val(r.getMarginDeltaPts())).average().orElse(0.0);
        double avgRet = subset.stream().mapToDouble(r -> val(r.getRetentionDeltaPts())).average().orElse(0.0);
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("pattern_code", code);
        p.put("title", title);
        p.put("occurrences", subset.size());
        p.put("success_rate_percent", Math.round((succ * 1000.0) / subset.size()) / 10.0);
        p.put("avg_revenue_delta_percent", Math.round(avgRev * 100.0) / 100.0);
        p.put("avg_margin_delta_pts", Math.round(avgMar * 100.0) / 100.0);
        p.put("avg_retention_delta_pts", Math.round(avgRet * 100.0) / 100.0);
        p.put("interpretation", interp);
        list.add(p);
    }

    private Map<String, Object> toMap(DecisionMemory r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", r.getId());
        m.put("strategy_title", r.getStrategyTitle());
        m.put("scenario_type", r.getScenarioType());
        m.put("baseline_revenue", val(r.getBaselineRevenue()));
        m.put("baseline_profit_margin", val(r.getBaselineProfitMargin()));
        m.put("baseline_customer_retention", val(r.getBaselineCustomerRetention()));
        m.put("baseline_cac", val(r.getBaselineCac()));
        m.put("baseline_efficiency", val(r.getBaselineEfficiency()));
        m.put("baseline_risk", val(r.getBaselineRisk()));
        m.put("price_change_pct", val(r.getPriceChangePercent()));
        m.put("marketing_spend_change_pct", val(r.getMarketingSpendChangePercent()));
        m.put("supplier_cost_change_pct", val(r.getSupplierCostChangePercent()));
        m.put("demand_change_pct", val(r.getDemandChangePercent()));
        m.put("actual_revenue", val(r.getActualRevenue()));
        m.put("actual_profit_margin", val(r.getActualProfitMargin()));
        m.put("actual_customer_retention", val(r.getActualCustomerRetention()));
        m.put("revenue_delta_percent", val(r.getRevenueDeltaPercent()));
        m.put("margin_delta_pts", val(r.getMarginDeltaPts()));
        m.put("retention_delta_pts", val(r.getRetentionDeltaPts()));
        m.put("cac_delta_percent", val(r.getCacDeltaPercent()));
        m.put("outcome_status", r.getOutcomeStatus());
        m.put("behaviour_pattern", r.getBehaviourPattern());
        m.put("lesson_learned", r.getLessonLearned());
        m.put("recommended_adjustment", r.getRecommendedAdjustment());
        m.put("recorded_at", r.getRecordedAt() != null ? r.getRecordedAt().toString() : null);
        return m;
    }

    private String classifyBehaviourPattern(String scType, double pChg, double mChg, double sChg, double retDelta, double marDelta, String status) {
        if ("PRICE_CHANGE".equals(scType) && pChg >= 10.0 && retDelta < -1.0) return "Price-Induced Retention Erosion";
        if ("PRICE_CHANGE".equals(scType) && marDelta > 0 && retDelta >= -1.0) return "Controlled Pricing Margin Expansion";
        if ("MARKETING_CHANGE".equals(scType) && mChg >= 30.0 && marDelta < 0) return "CAC-Inflated Scaling";
        if ("MARKETING_CHANGE".equals(scType) && "SUCCESS".equals(status)) return "Balanced Acquisition Growth";
        if ("SUPPLIER_COST_CHANGE".equals(scType) && sChg > 0) return "Supply-Cost Margin Compression";
        return "SUCCESS".equals(status) ? "Resilient Strategic Execution" : "Operational Variance Exposure";
    }

    private String buildAutoLesson(String scType, double pChg, double mChg, double revDelta, double marDelta, double retDelta, String notes) {
        if ("PRICE_CHANGE".equals(scType) && retDelta < -1.0) {
            return String.format("Price change of %+.1f%% caused customer retention to drop by %.2f pts (revenue %+.2f%%). High customer price sensitivity detected.", pChg, retDelta, revDelta);
        }
        if ("MARKETING_CHANGE".equals(scType) && marDelta < -1.5) {
            return String.format("Marketing shift of %+.1f%% moved revenue %+.2f%% but compressed profit margin by %.2f pts due to acquisition overhead.", mChg, revDelta, marDelta);
        }
        String base = String.format("Executed %s resulting in %+.2f%% revenue, %+.2f pts margin, and %+.2f pts retention.", scType.replace('_', ' '), revDelta, marDelta, retDelta);
        return (notes != null && !notes.isBlank()) ? base + " Note: " + notes : base;
    }

    private String buildRecommendedAdjustment(String scType, double pChg, double mChg, String status, double retDelta) {
        if ("PRICE_CHANGE".equals(scType) && (pChg >= 10.0 || retDelta < -1.0)) {
            return "Consider a smaller increase (+5% to +8%) or a segmented pricing strategy.";
        }
        if ("MARKETING_CHANGE".equals(scType) && mChg >= 30.0 && !"SUCCESS".equals(status)) {
            return "Phase marketing spend increases below +25% and verify CAC payback.";
        }
        if ("UNSUCCESSFUL".equals(status)) {
            return "Run a smaller pilot and add retention/margin guardrails before full rollout.";
        }
        return "Replicate under similar baseline retention and margin conditions.";
    }

    private BigDecimal pctDelta(BigDecimal base, BigDecimal actual) {
        if (base == null || base.compareTo(BigDecimal.ZERO) <= 0 || actual == null) return BigDecimal.ZERO;
        return actual.subtract(base).divide(base, 4, RoundingMode.HALF_UP)
                .multiply(BigDecimal.valueOf(100)).setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal bd(double v) {
        return BigDecimal.valueOf(Double.isFinite(v) ? v : 0.0).setScale(2, RoundingMode.HALF_UP);
    }

    private double val(BigDecimal b) {
        return b != null ? b.doubleValue() : 0.0;
    }

    private double toDouble(Object o) {
        if (o instanceof Number n) return n.doubleValue();
        if (o != null) {
            try { return Double.parseDouble(String.valueOf(o)); } catch (NumberFormatException ignored) {}
        }
        return 0.0;
    }
}
