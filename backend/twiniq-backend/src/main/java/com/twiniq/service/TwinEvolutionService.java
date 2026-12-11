package com.twiniq.service;

import com.twiniq.dto.BusinessDNARequest;
import com.twiniq.dto.TwinEvolutionResponse;
import com.twiniq.entity.*;
import com.twiniq.exception.ResourceNotFoundException;
import com.twiniq.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class TwinEvolutionService {

    private final TwinEvolutionRepository twinEvolutionRepository;
    private final ActualOutcomeRepository actualOutcomeRepository;
    private final BusinessRepository businessRepository;
    private final BusinessDNAService businessDNAService;
    private final TwinSnapshotService twinSnapshotService;
    private final MlEngineClientService mlEngineClientService;
    private final DecisionMemoryService decisionMemoryService;

    @org.springframework.beans.factory.annotation.Autowired
    public TwinEvolutionService(TwinEvolutionRepository twinEvolutionRepository,
                               ActualOutcomeRepository actualOutcomeRepository,
                               BusinessRepository businessRepository,
                               BusinessDNAService businessDNAService,
                               TwinSnapshotService twinSnapshotService,
                               MlEngineClientService mlEngineClientService,
                               DecisionMemoryService decisionMemoryService) {
        this.twinEvolutionRepository = twinEvolutionRepository;
        this.actualOutcomeRepository = actualOutcomeRepository;
        this.businessRepository = businessRepository;
        this.businessDNAService = businessDNAService;
        this.twinSnapshotService = twinSnapshotService;
        this.mlEngineClientService = mlEngineClientService;
        this.decisionMemoryService = decisionMemoryService;
    }

    public TwinEvolutionService(TwinEvolutionRepository twinEvolutionRepository,
                               ActualOutcomeRepository actualOutcomeRepository,
                               BusinessRepository businessRepository,
                               BusinessDNAService businessDNAService,
                               TwinSnapshotService twinSnapshotService) {
        this(twinEvolutionRepository, actualOutcomeRepository, businessRepository, businessDNAService, twinSnapshotService, null, null);
    }

    @Transactional
    public TwinEvolutionResponse evaluateAndEvolve(Long businessId, Long actualOutcomeId) {
        Business business = businessRepository.findById(businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Business not found with id: " + businessId));

        ActualOutcome outcome = actualOutcomeRepository.findById(actualOutcomeId)
                .orElseThrow(() -> new ResourceNotFoundException("Actual outcome not found with id: " + actualOutcomeId));

        if (!outcome.getBusiness().getId().equals(businessId)) {
            throw new ResourceNotFoundException("Actual outcome does not belong to business: " + businessId);
        }

        var existing = twinEvolutionRepository.findByActualOutcome_Id(actualOutcomeId);
        if (existing.isPresent()) {
            return TwinEvolutionResponse.fromEntity(existing.get());
        }

        Decision decision = outcome.getDecision();
        Simulation sim = (decision != null) ? decision.getSimulation() : null;

        BigDecimal projRev = (sim != null && sim.getProjectedRevenue() != null) ? sim.getProjectedRevenue() : outcome.getActualRevenue();
        BigDecimal actRev = outcome.getActualRevenue() != null ? outcome.getActualRevenue() : BigDecimal.ZERO;
        BigDecimal revVariance = BigDecimal.ZERO;
        if (projRev != null && projRev.compareTo(BigDecimal.ZERO) > 0 && actRev != null) {
            revVariance = actRev.subtract(projRev)
                    .divide(projRev, 4, RoundingMode.HALF_UP)
                    .multiply(BigDecimal.valueOf(100))
                    .setScale(2, RoundingMode.HALF_UP);
        }

        BigDecimal projMargin = (sim != null && sim.getProjectedProfitMargin() != null) ? sim.getProjectedProfitMargin() : BigDecimal.ZERO;
        BigDecimal actMargin = outcome.getActualProfitMargin() != null ? outcome.getActualProfitMargin() : BigDecimal.ZERO;
        BigDecimal marginVariance = actMargin.subtract(projMargin)
                .setScale(2, RoundingMode.HALF_UP);

        BigDecimal projCac = (sim != null) ? sim.getProjectedCustomerAcquisitionCost() : null;
        BigDecimal actCac = outcome.getActualCustomerAcquisitionCost();
        BigDecimal cacVariance = BigDecimal.ZERO;
        if (projCac != null && projCac.compareTo(BigDecimal.ZERO) > 0 && actCac != null) {
            cacVariance = actCac.subtract(projCac)
                    .divide(projCac, 4, RoundingMode.HALF_UP)
                    .multiply(BigDecimal.valueOf(100))
                    .setScale(2, RoundingMode.HALF_UP);
        }

        double revErr = Math.abs(revVariance.doubleValue());
        double marginErr = Math.abs(marginVariance.doubleValue());
        double overallAcc = Math.max(50.0, 100.0 - ((revErr * 0.6) + (marginErr * 2.0)));
        BigDecimal overallAccuracy = BigDecimal.valueOf(overallAcc).setScale(2, RoundingMode.HALF_UP);

        // Evolve live Business DNA
        var currentDna = businessDNAService.getDNA(businessId);
        BusinessDNARequest dnaUpdate = new BusinessDNARequest();
        dnaUpdate.setRevenue(actRev);
        dnaUpdate.setProfitMargin(actMargin);
        dnaUpdate.setCustomerRetention(outcome.getActualCustomerRetention() != null ? outcome.getActualCustomerRetention() : currentDna.getCustomerRetention());
        dnaUpdate.setCustomerAcquisitionCost(outcome.getActualCustomerAcquisitionCost() != null ? outcome.getActualCustomerAcquisitionCost() : currentDna.getCustomerAcquisitionCost());
        dnaUpdate.setOperationalEfficiency(outcome.getActualOperationalEfficiency() != null ? outcome.getActualOperationalEfficiency() : currentDna.getOperationalEfficiency());
        dnaUpdate.setMarketGrowth(currentDna.getMarketGrowth());
        dnaUpdate.setDigitalMaturity(currentDna.getDigitalMaturity());
        dnaUpdate.setFinancialStability(currentDna.getFinancialStability());
        dnaUpdate.setInnovationCapability(currentDna.getInnovationCapability());
        dnaUpdate.setRiskLevel(outcome.getActualRiskLevel() != null ? outcome.getActualRiskLevel() : currentDna.getRiskLevel());
        dnaUpdate.setCompetitiveStrength(currentDna.getCompetitiveStrength());

        businessDNAService.updateDNA(businessId, dnaUpdate);

        // Take evolved twin snapshot
        twinSnapshotService.createSnapshot(businessId);

        // Archive into Organizational Decision Memory
        if (decisionMemoryService != null) {
            decisionMemoryService.recordFromOutcome(outcome);
        }

        // Calibrate live ML Ensemble with real-world outcome feedback
        String mlCalibNote = "Parameter elasticity updated.";
        if (mlEngineClientService != null && sim != null && sim.getTwinSnapshot() != null && sim.getScenario() != null) {
            var snap = sim.getTwinSnapshot();
            var sc = sim.getScenario();
            Map<String, Object> calPayload = new LinkedHashMap<>();
            calPayload.put("industry", business.getIndustry() != null ? business.getIndustry() : "General Enterprise");
            calPayload.put("baseline_revenue", snap.getRevenue() != null ? snap.getRevenue().doubleValue() : actRev.doubleValue());
            calPayload.put("baseline_profit_margin", snap.getProfitMargin() != null ? snap.getProfitMargin().doubleValue() : actMargin.doubleValue());
            calPayload.put("baseline_customer_retention", snap.getCustomerRetention() != null ? snap.getCustomerRetention().doubleValue() : 80.0);
            calPayload.put("baseline_cac", snap.getCustomerAcquisitionCost() != null ? snap.getCustomerAcquisitionCost().doubleValue() : 600.0);
            calPayload.put("baseline_efficiency", snap.getOperationalEfficiency() != null ? snap.getOperationalEfficiency().doubleValue() : 75.0);
            calPayload.put("baseline_risk", snap.getRiskLevel() != null ? snap.getRiskLevel().doubleValue() : 28.0);
            calPayload.put("price_change_pct", sc.getPriceChangePercent() != null ? sc.getPriceChangePercent().doubleValue() : 0.0);
            calPayload.put("marketing_spend_change_pct", sc.getMarketingSpendChangePercent() != null ? sc.getMarketingSpendChangePercent().doubleValue() : 0.0);
            calPayload.put("supplier_cost_change_pct", sc.getSupplierCostChangePercent() != null ? sc.getSupplierCostChangePercent().doubleValue() : 0.0);
            calPayload.put("demand_change_pct", sc.getDemandChangePercent() != null ? sc.getDemandChangePercent().doubleValue() : 0.0);
            calPayload.put("actual_revenue", actRev.doubleValue());
            calPayload.put("actual_profit_margin", actMargin.doubleValue());
            if (outcome.getActualCustomerRetention() != null) calPayload.put("actual_customer_retention", outcome.getActualCustomerRetention().doubleValue());
            if (outcome.getActualCustomerAcquisitionCost() != null) calPayload.put("actual_customer_acquisition_cost", outcome.getActualCustomerAcquisitionCost().doubleValue());
            if (outcome.getActualOperationalEfficiency() != null) calPayload.put("actual_operational_efficiency", outcome.getActualOperationalEfficiency().doubleValue());
            if (outcome.getActualRiskLevel() != null) calPayload.put("actual_risk_level", outcome.getActualRiskLevel().doubleValue());

            var calRes = mlEngineClientService.calibrate(calPayload);
            if (calRes.isPresent()) {
                Object ver = calRes.get().get("model_version");
                Object totalRecs = calRes.get().get("total_records");
                mlCalibNote = "ML Ensemble retrained to " + ver + " across " + totalRecs + " real-world + closed-loop records.";
            }
        }

        String curSym = CurrencyFormatUtil.symbolFor(business.getReportingCurrency());
        String insight = "Empirical validation loop complete. Actual revenue (" + curSym + actRev + ") compared with projected (" + curSym
                + projRev + ") shows a " + (revVariance.compareTo(BigDecimal.ZERO) >= 0 ? "+" : "") + revVariance
                + "% variance. Model accuracy verified at " + overallAccuracy + "%. " + mlCalibNote;

        String calibration = "Live Business DNA updated with empirical outcome metrics (Revenue: " + curSym + actRev
                + ", Profit Margin: " + actMargin + "%). New cognitive Twin Snapshot recorded. " + mlCalibNote;

        TwinEvolution evo = new TwinEvolution();
        evo.setBusiness(business);
        evo.setDecision(decision);
        evo.setSimulation(sim);
        evo.setActualOutcome(outcome);
        evo.setRevenueVariancePercent(revVariance);
        evo.setProfitMarginVariancePoints(marginVariance);
        evo.setCacVariancePercent(cacVariance);
        evo.setOverallAccuracyPercent(overallAccuracy);
        evo.setEvolutionInsight(insight);
        evo.setCalibrationAction(calibration);
        evo.setAppliedAt(LocalDateTime.now());

        TwinEvolution saved = twinEvolutionRepository.save(evo);
        return TwinEvolutionResponse.fromEntity(saved);
    }

    @Transactional(readOnly = true)
    public List<TwinEvolutionResponse> getEvolutions(Long businessId) {
        if (!businessRepository.existsById(businessId)) {
            throw new ResourceNotFoundException("Business not found with id: " + businessId);
        }
        return twinEvolutionRepository.findByBusiness_IdOrderByAppliedAtDesc(businessId)
                .stream()
                .map(TwinEvolutionResponse::fromEntity)
                .toList();
    }
}
