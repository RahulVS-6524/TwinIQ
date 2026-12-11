package com.twiniq;

import com.twiniq.service.DecisionMemoryService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
public class DecisionMemoryServiceTest {

    @Autowired
    private DecisionMemoryService decisionMemoryService;

    @Test
    @DisplayName("Proposing a +15% price increase retrieves prior retention-loss precedent and emits segmented pricing warning")
    void testPriceIncreaseMemoryRecall() {
        Map<String, Object> query = Map.of(
                "scenarioType", "PRICE_CHANGE",
                "priceChangePercent", 15.0,
                "marketingSpendChangePercent", 0.0,
                "supplierCostChangePercent", 0.0,
                "demandChangePercent", 0.0
        );

        Map<String, Object> result = decisionMemoryService.retrieveSimilarDecisions(1L, query);
        assertNotNull(result);
        assertEquals("WARNING", result.get("advisory_severity"));
        String msg = String.valueOf(result.get("advisory_message")).toLowerCase();
        assertTrue(msg.contains("retention") && (msg.contains("smaller") || msg.contains("segmented")),
                "Advisory should warn about declining customer retention and recommend smaller/segmented pricing, got: " + msg);

        Object precedents = result.get("similar_precedents");
        assertInstanceOf(List.class, precedents);
        assertFalse(((List<?>) precedents).isEmpty(), "Should return ranked similar precedents");
    }

    @Test
    @DisplayName("Memory overview returns successful/unsuccessful counts and mined behaviour patterns")
    void testMemoryOverviewAndPatterns() {
        Map<String, Object> overview = decisionMemoryService.getMemoryOverview(1L);
        assertNotNull(overview);
        assertNotNull(overview.get("summary"));
        assertInstanceOf(List.class, overview.get("records"));
        assertFalse(((List<?>) overview.get("records")).isEmpty());
        assertInstanceOf(List.class, overview.get("behaviour_patterns"));
        assertFalse(((List<?>) overview.get("behaviour_patterns")).isEmpty());
    }
}
