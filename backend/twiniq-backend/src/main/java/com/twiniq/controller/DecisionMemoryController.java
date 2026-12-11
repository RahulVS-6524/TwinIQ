package com.twiniq.controller;

import com.twiniq.exception.ResourceNotFoundException;
import com.twiniq.service.DecisionMemoryService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/businesses/{businessId}/memory")
@PreAuthorize("@businessSecurityService.canAccessBusiness(authentication, #businessId)")
public class DecisionMemoryController {

    private final DecisionMemoryService decisionMemoryService;

    public DecisionMemoryController(DecisionMemoryService decisionMemoryService) {
        this.decisionMemoryService = decisionMemoryService;
    }

    @GetMapping
    public ResponseEntity<?> getMemoryOverview(@PathVariable Long businessId) {
        try {
            return ResponseEntity.ok(decisionMemoryService.getMemoryOverview(businessId));
        } catch (ResourceNotFoundException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(e.getMessage());
        }
    }

    @PostMapping("/retrieve")
    public ResponseEntity<?> retrieveSimilarDecisions(
            @PathVariable Long businessId,
            @RequestBody(required = false) Map<String, Object> query) {
        try {
            return ResponseEntity.ok(decisionMemoryService.retrieveSimilarDecisions(businessId, query));
        } catch (ResourceNotFoundException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(e.getMessage());
        }
    }

    @PostMapping
    public ResponseEntity<?> recordCustomMemory(
            @PathVariable Long businessId,
            @RequestBody Map<String, Object> body) {
        try {
            return ResponseEntity.status(HttpStatus.CREATED)
                    .body(decisionMemoryService.recordCustomMemory(businessId, body));
        } catch (ResourceNotFoundException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(e.getMessage());
        }
    }
}
