package com.twiniq.controller;

import com.twiniq.dto.BusinessDNAResponse;
import com.twiniq.dto.TwinSnapshotResponse;
import com.twiniq.entity.Business;
import com.twiniq.exception.ResourceNotFoundException;
import com.twiniq.service.BusinessDNAService;
import com.twiniq.service.BusinessService;
import com.twiniq.service.CurrencyFormatUtil;
import com.twiniq.service.ExchangeRateService;
import com.twiniq.service.MlEngineClientService;
import com.twiniq.service.TwinSnapshotService;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.*;

@RestController
@RequestMapping("/api")
public class MlController {

    private final MlEngineClientService mlEngineClientService;
    private final BusinessService businessService;
    private final BusinessDNAService businessDNAService;
    private final TwinSnapshotService twinSnapshotService;
    private final ExchangeRateService exchangeRateService;

    public MlController(MlEngineClientService mlEngineClientService,
                        BusinessService businessService,
                        BusinessDNAService businessDNAService,
                        TwinSnapshotService twinSnapshotService,
                        ExchangeRateService exchangeRateService) {
        this.mlEngineClientService = mlEngineClientService;
        this.businessService = businessService;
        this.businessDNAService = businessDNAService;
        this.twinSnapshotService = twinSnapshotService;
        this.exchangeRateService = exchangeRateService;
    }

    @GetMapping("/ml/status")
    public ResponseEntity<Map<String, Object>> getMlStatus() {
        return ResponseEntity.ok(
                mlEngineClientService.getStatus().orElse(mlEngineClientService.offlineStatusFallback())
        );
    }

    @GetMapping("/ml/datasets")
    public ResponseEntity<Map<String, Object>> getMlDatasets(@RequestParam(defaultValue = "12") int limit) {
        return ResponseEntity.ok(
                mlEngineClientService.getDatasets(limit).orElse(Map.of("status", "OFFLINE", "sample_records", List.of()))
        );
    }

    @PostMapping("/ml/train")
    public ResponseEntity<Map<String, Object>> triggerTraining(@RequestBody(required = false) Map<String, Object> body) {
        boolean forceDownload = body != null && Boolean.TRUE.equals(body.get("force_download"));
        var res = mlEngineClientService.train(forceDownload);
        if (res.isPresent()) {
            return ResponseEntity.ok(res.get());
        }
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(Map.of("error", "ML Engine is currently offline. Start ai-engine on port 8000."));
    }

    @PostMapping(value = "/ml/upload-train", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<Map<String, Object>> uploadAndTrainCsv(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "industry", defaultValue = "Custom Enterprise") String industry) {
        try {
            if (file.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "Uploaded CSV file is empty."));
            }
            var res = mlEngineClientService.uploadAndTrainCsv(file.getBytes(), file.getOriginalFilename(), industry);
            if (res.isPresent()) {
                return ResponseEntity.ok(res.get());
            }
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("error", "ML Engine unavailable or invalid CSV schema."));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @PostMapping("/businesses/{businessId}/ml/what-if")
    @PreAuthorize("@businessSecurityService.canAccessBusiness(authentication, #businessId)")
    public ResponseEntity<Map<String, Object>> runWhatIfMl(
            @PathVariable Long businessId,
            @RequestBody Map<String, Object> levers) {
        Business biz = businessService.getBusinessById(businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Business not found with id: " + businessId));
        BusinessDNAResponse dna = businessDNAService.getDNA(businessId);
        String opCurr = CurrencyFormatUtil.resolveCode(biz.getPrimaryOperatingCurrency());
        String repCurr = CurrencyFormatUtil.resolveCode(biz.getReportingCurrency() != null ? biz.getReportingCurrency() : opCurr);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("industry", biz.getIndustry() != null ? biz.getIndustry() : "General Enterprise");
        payload.put("scenario_type", "MULTI_LEVER_WHAT_IF");
        payload.put("operating_currency", opCurr);
        payload.put("reporting_currency", repCurr);
        attachFxRateToUsd(payload, repCurr);
        payload.put("baseline_revenue", dna.getRevenue() != null ? dna.getRevenue().doubleValue() : 1000000.0);
        payload.put("baseline_profit_margin", dna.getProfitMargin() != null ? dna.getProfitMargin().doubleValue() : 15.0);
        payload.put("baseline_customer_retention", dna.getCustomerRetention() != null ? dna.getCustomerRetention().doubleValue() : 80.0);
        payload.put("baseline_cac", dna.getCustomerAcquisitionCost() != null ? dna.getCustomerAcquisitionCost().doubleValue() : 600.0);
        payload.put("baseline_efficiency", dna.getOperationalEfficiency() != null ? dna.getOperationalEfficiency().doubleValue() : 75.0);
        payload.put("baseline_risk", dna.getRiskLevel() != null ? dna.getRiskLevel().doubleValue() : 28.0);
        payload.put("price_change_pct", toDouble(levers.get("price_change_pct"), 0.0));
        payload.put("marketing_spend_change_pct", toDouble(levers.get("marketing_spend_change_pct"), 0.0));
        payload.put("supplier_cost_change_pct", toDouble(levers.get("supplier_cost_change_pct"), 0.0));
        payload.put("demand_change_pct", toDouble(levers.get("demand_change_pct"), 0.0));

        var res = mlEngineClientService.predictSimulation(payload);
        if (res.isPresent()) {
            return ResponseEntity.ok(res.get());
        }
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(Map.of("error", "ML Engine unavailable"));
    }

    @PostMapping("/businesses/{businessId}/ml/forecast")
    @PreAuthorize("@businessSecurityService.canAccessBusiness(authentication, #businessId)")
    public ResponseEntity<Map<String, Object>> runMlForecast(
            @PathVariable Long businessId,
            @RequestBody(required = false) Map<String, Object> body) {
        Business biz = businessService.getBusinessById(businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Business not found with id: " + businessId));
        BusinessDNAResponse dna = businessDNAService.getDNA(businessId);
        List<TwinSnapshotResponse> snaps = twinSnapshotService.getSnapshots(businessId);
        String opCurr = CurrencyFormatUtil.resolveCode(biz.getPrimaryOperatingCurrency());
        String repCurr = CurrencyFormatUtil.resolveCode(biz.getReportingCurrency() != null ? biz.getReportingCurrency() : opCurr);

        // Sort oldest -> newest for trend fitting
        List<Map<String, Object>> snapMaps = new ArrayList<>();
        List<TwinSnapshotResponse> chronological = new ArrayList<>(snaps);
        Collections.reverse(chronological);
        for (TwinSnapshotResponse s : chronological) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("revenue", s.getRevenue() != null ? s.getRevenue().doubleValue() : 0.0);
            m.put("profitMargin", s.getProfitMargin() != null ? s.getProfitMargin().doubleValue() : 0.0);
            m.put("customerRetention", s.getCustomerRetention() != null ? s.getCustomerRetention().doubleValue() : 0.0);
            m.put("customerAcquisitionCost", s.getCustomerAcquisitionCost() != null ? s.getCustomerAcquisitionCost().doubleValue() : 0.0);
            snapMaps.add(m);
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("industry", biz.getIndustry() != null ? biz.getIndustry() : "General Enterprise");
        payload.put("operating_currency", opCurr);
        payload.put("reporting_currency", repCurr);
        attachFxRateToUsd(payload, repCurr);
        payload.put("metric", body != null && body.get("metric") != null ? String.valueOf(body.get("metric")) : "revenue");
        payload.put("horizon_days", body != null && body.get("horizon_days") instanceof Number n ? n.intValue() : 90);
        payload.put("baseline_revenue", dna.getRevenue() != null ? dna.getRevenue().doubleValue() : 1250000.0);
        payload.put("baseline_profit_margin", dna.getProfitMargin() != null ? dna.getProfitMargin().doubleValue() : 20.0);
        payload.put("baseline_customer_retention", dna.getCustomerRetention() != null ? dna.getCustomerRetention().doubleValue() : 82.0);
        payload.put("baseline_cac", dna.getCustomerAcquisitionCost() != null ? dna.getCustomerAcquisitionCost().doubleValue() : 850.0);
        payload.put("baseline_efficiency", dna.getOperationalEfficiency() != null ? dna.getOperationalEfficiency().doubleValue() : 75.0);
        payload.put("baseline_risk", dna.getRiskLevel() != null ? dna.getRiskLevel().doubleValue() : 28.0);
        payload.put("snapshots", snapMaps);

        var res = mlEngineClientService.forecast(payload);
        if (res.isPresent()) {
            return ResponseEntity.ok(res.get());
        }
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(Map.of("error", "ML Engine unavailable"));
    }

    private void attachFxRateToUsd(Map<String, Object> payload, String currencyCode) {
        try {
            var fx = exchangeRateService.getExchangeRate(currencyCode, "USD", null);
            payload.put("fx_rate_to_usd", fx.rate().doubleValue());
            payload.put("fx_rate_provider", fx.provider());
            payload.put("fx_rate_date", fx.rateDate().toString());
        } catch (Exception ignored) {
        }
    }

    private double toDouble(Object v, double fallback) {
        if (v instanceof Number n) return n.doubleValue();
        if (v != null) {
            try {
                return Double.parseDouble(String.valueOf(v));
            } catch (NumberFormatException ignored) {
            }
        }
        return fallback;
    }
}
