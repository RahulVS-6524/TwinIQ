package com.twiniq.controller;

import com.twiniq.entity.Currency;
import com.twiniq.exception.FxRateUnavailableException;
import com.twiniq.exception.ResourceNotFoundException;
import com.twiniq.service.ExchangeRateService;
import com.twiniq.service.GlobalFinanceService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class GlobalFinanceController {

    private final ExchangeRateService exchangeRateService;
    private final GlobalFinanceService globalFinanceService;

    public GlobalFinanceController(ExchangeRateService exchangeRateService,
                                   GlobalFinanceService globalFinanceService) {
        this.exchangeRateService = exchangeRateService;
        this.globalFinanceService = globalFinanceService;
    }

    // ---- Global Currencies & Live/Historical FX Engine ----

    @GetMapping("/currencies")
    public ResponseEntity<?> listCurrencies() {
        return ResponseEntity.ok(exchangeRateService.getAllCurrencies());
    }

    @PostMapping("/currencies")
    @PreAuthorize("hasAuthority('ROLE_ADMIN')")
    public ResponseEntity<?> registerCurrency(@RequestBody Currency currency) {
        return ResponseEntity.status(HttpStatus.CREATED).body(exchangeRateService.registerCurrency(currency));
    }

    @GetMapping("/fx/rates")
    public ResponseEntity<?> getRateMatrix(@RequestParam(defaultValue = "USD") String base) {
        return ResponseEntity.ok(exchangeRateService.getRateMatrixForBase(base));
    }

    @GetMapping("/fx/rate")
    public ResponseEntity<?> getSingleRate(
            @RequestParam String from,
            @RequestParam String to,
            @RequestParam(required = false) String date) {
        try {
            LocalDate histDate = (date != null && !date.isBlank()) ? LocalDate.parse(date) : null;
            return ResponseEntity.ok(exchangeRateService.getExchangeRate(from, to, histDate));
        } catch (FxRateUnavailableException ex) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of("error", ex.getMessage()));
        }
    }

    @PostMapping("/fx/convert")
    public ResponseEntity<?> convert(@RequestBody Map<String, Object> body, Authentication auth) {
        try {
            BigDecimal amount = new BigDecimal(String.valueOf(body.get("amount")));
            String from = String.valueOf(body.get("from"));
            String to = String.valueOf(body.get("to"));
            LocalDate histDate = body.get("date") != null && !String.valueOf(body.get("date")).isBlank()
                    ? LocalDate.parse(String.valueOf(body.get("date"))) : null;
            Long businessId = body.get("businessId") instanceof Number n ? n.longValue() : null;
            String user = auth != null ? auth.getName() : "system";
            return ResponseEntity.ok(exchangeRateService.convertCurrency(amount, from, to, histDate, businessId, user));
        } catch (FxRateUnavailableException ex) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of("error", ex.getMessage()));
        } catch (Exception ex) {
            return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
        }
    }

    @PostMapping("/fx/override")
    @PreAuthorize("hasAuthority('ROLE_ADMIN')")
    public ResponseEntity<?> manualOverride(@RequestBody Map<String, Object> body, Authentication auth) {
        try {
            String base = String.valueOf(body.get("baseCurrency"));
            String target = String.valueOf(body.get("targetCurrency"));
            BigDecimal rate = new BigDecimal(String.valueOf(body.get("rate")));
            LocalDate date = body.get("rateDate") != null && !String.valueOf(body.get("rateDate")).isBlank()
                    ? LocalDate.parse(String.valueOf(body.get("rateDate"))) : LocalDate.now();
            String reason = body.get("reason") != null ? String.valueOf(body.get("reason")) : "Manual override";
            String admin = auth != null ? auth.getName() : "admin";
            return ResponseEntity.status(HttpStatus.CREATED)
                    .body(exchangeRateService.setManualOverride(base, target, rate, date, admin, reason));
        } catch (Exception ex) {
            return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
        }
    }

    @GetMapping("/fx/conversions")
    public ResponseEntity<?> recentConversions(@RequestParam(required = false) Long businessId) {
        return ResponseEntity.ok(exchangeRateService.getRecentConversions(businessId));
    }

    // ---- Business-Scoped Multi-Currency Financial Intelligence ----

    @PutMapping("/businesses/{businessId}/currency-config")
    @PreAuthorize("@businessSecurityService.canAccessBusiness(authentication, #businessId)")
    public ResponseEntity<?> updateCurrencyConfig(
            @PathVariable Long businessId,
            @RequestBody Map<String, Object> body,
            Authentication auth) {
        return ResponseEntity.ok(globalFinanceService.updateCurrencyConfig(businessId, body, auth != null ? auth.getName() : "system"));
    }

    @PostMapping("/businesses/{businessId}/transactions")
    @PreAuthorize("@businessSecurityService.canAccessBusiness(authentication, #businessId)")
    public ResponseEntity<?> recordTransaction(
            @PathVariable Long businessId,
            @RequestBody Map<String, Object> body,
            Authentication auth) {
        try {
            return ResponseEntity.status(HttpStatus.CREATED)
                    .body(globalFinanceService.recordTransaction(businessId, body, auth != null ? auth.getName() : "system"));
        } catch (FxRateUnavailableException ex) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of("error", ex.getMessage()));
        } catch (ResourceNotFoundException ex) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", ex.getMessage()));
        } catch (Exception ex) {
            return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
        }
    }

    @PostMapping("/businesses/{businessId}/transactions/{txId}/settle")
    @PreAuthorize("@businessSecurityService.canAccessBusiness(authentication, #businessId)")
    public ResponseEntity<?> settleTransaction(
            @PathVariable Long businessId,
            @PathVariable Long txId,
            @RequestBody(required = false) Map<String, Object> body,
            Authentication auth) {
        try {
            LocalDate settleDate = body != null && body.get("settlementDate") != null
                    ? LocalDate.parse(String.valueOf(body.get("settlementDate"))) : LocalDate.now();
            return ResponseEntity.ok(globalFinanceService.settleTransaction(businessId, txId, settleDate, auth != null ? auth.getName() : "system"));
        } catch (FxRateUnavailableException ex) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of("error", ex.getMessage()));
        }
    }

    @GetMapping("/businesses/{businessId}/transactions")
    @PreAuthorize("@businessSecurityService.canAccessBusiness(authentication, #businessId)")
    public ResponseEntity<?> getTransactions(@PathVariable Long businessId) {
        return ResponseEntity.ok(globalFinanceService.getTransactions(businessId));
    }

    @PostMapping("/businesses/{businessId}/global-revenue")
    @PreAuthorize("@businessSecurityService.canAccessBusiness(authentication, #businessId)")
    public ResponseEntity<?> recordMarketRevenue(
            @PathVariable Long businessId,
            @RequestBody Map<String, Object> body) {
        try {
            return ResponseEntity.status(HttpStatus.CREATED)
                    .body(globalFinanceService.recordMarketRevenue(businessId, body));
        } catch (FxRateUnavailableException ex) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of("error", ex.getMessage()));
        }
    }

    @GetMapping("/businesses/{businessId}/global-revenue")
    @PreAuthorize("@businessSecurityService.canAccessBusiness(authentication, #businessId)")
    public ResponseEntity<?> getGlobalRevenueDashboard(
            @PathVariable Long businessId,
            @RequestParam(required = false) String reportingCurrency) {
        return ResponseEntity.ok(globalFinanceService.getGlobalRevenueDashboard(businessId, reportingCurrency));
    }

    @PostMapping("/businesses/{businessId}/global-targets")
    @PreAuthorize("@businessSecurityService.canAccessBusiness(authentication, #businessId)")
    public ResponseEntity<?> createGlobalTarget(
            @PathVariable Long businessId,
            @RequestBody Map<String, Object> body) {
        try {
            return ResponseEntity.status(HttpStatus.CREATED)
                    .body(globalFinanceService.createGlobalTarget(businessId, body));
        } catch (FxRateUnavailableException ex) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of("error", ex.getMessage()));
        }
    }

    @GetMapping("/businesses/{businessId}/global-targets")
    @PreAuthorize("@businessSecurityService.canAccessBusiness(authentication, #businessId)")
    public ResponseEntity<?> getGlobalTargets(@PathVariable Long businessId) {
        return ResponseEntity.ok(globalFinanceService.getGlobalTargets(businessId));
    }

    @PostMapping("/businesses/{businessId}/fx-exposures")
    @PreAuthorize("@businessSecurityService.canAccessBusiness(authentication, #businessId)")
    public ResponseEntity<?> createExposure(
            @PathVariable Long businessId,
            @RequestBody Map<String, Object> body) {
        try {
            return ResponseEntity.status(HttpStatus.CREATED)
                    .body(globalFinanceService.createExposure(businessId, body));
        } catch (FxRateUnavailableException ex) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of("error", ex.getMessage()));
        }
    }

    @GetMapping("/businesses/{businessId}/fx-exposures")
    @PreAuthorize("@businessSecurityService.canAccessBusiness(authentication, #businessId)")
    public ResponseEntity<?> getExposures(@PathVariable Long businessId) {
        return ResponseEntity.ok(globalFinanceService.getExposures(businessId));
    }

    @PostMapping("/businesses/{businessId}/fx-risk/simulate")
    @PreAuthorize("@businessSecurityService.canAccessBusiness(authentication, #businessId)")
    public ResponseEntity<?> simulateCurrencyRisk(
            @PathVariable Long businessId,
            @RequestBody Map<String, Object> body) {
        try {
            return ResponseEntity.status(HttpStatus.CREATED)
                    .body(globalFinanceService.runCurrencyRiskSimulation(businessId, body));
        } catch (FxRateUnavailableException ex) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of("error", ex.getMessage()));
        }
    }

    @GetMapping("/businesses/{businessId}/fx-risk")
    @PreAuthorize("@businessSecurityService.canAccessBusiness(authentication, #businessId)")
    public ResponseEntity<?> getCurrencyRiskScenarios(@PathVariable Long businessId) {
        return ResponseEntity.ok(globalFinanceService.getCurrencyRiskScenarios(businessId));
    }

    @GetMapping("/businesses/{businessId}/global-reports")
    @PreAuthorize("@businessSecurityService.canAccessBusiness(authentication, #businessId)")
    public ResponseEntity<?> getGlobalReports(@PathVariable Long businessId) {
        return ResponseEntity.ok(globalFinanceService.getGlobalReports(businessId));
    }
}
