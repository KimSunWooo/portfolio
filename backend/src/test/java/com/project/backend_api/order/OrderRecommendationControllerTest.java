package com.project.backend_api.order;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class OrderRecommendationControllerTest {
    @Test
    void recommendationUsesSalesQuantityAndInventoryWithoutOrdering() {
        // 30개 / 30일, 조달 7일 + 안전 7일, 실사 5개와 입고 예정 2개.
        assertEquals(7, OrderRecommendationController.suggested(30, 30, 14, 5, 2));
        assertEquals(0, OrderRecommendationController.suggested(30, 30, 14, 20, 0));
    }

    @Test
    void seededDemoSalesAffectOnlyScenarioInventory() {
        assertEquals(25, OrderRecommendationController.scenarioStock("DEMO", 40, 15));
        assertEquals(0, OrderRecommendationController.scenarioStock("DEMO", 10, 15));
        assertEquals(40, OrderRecommendationController.scenarioStock("LIVE", 40, 15));
    }
}
