package com.ecommerce.backend.DTO.response;

import java.util.List;

public record CorporateDashboardResponse(
    Long storeId,
    String currency,
    List<KpiMetric> kpis,
    List<CatalogItem> catalogItems,
    List<InventoryAlert> inventoryAlerts,
    List<FulfillmentStage> fulfillmentStages,
    List<AnalyticsItem> analytics,
    List<CustomerSegment> customerSegments,
    List<RevenueItem> revenueBreakdown,
    List<ReviewItem> reviews
) {
    public record KpiMetric(String label, double value, String formattedValue, String change, String tone, String icon) {}
    public record CatalogItem(String name, String sku, String category, int stock, String formattedPrice, String status) {}
    public record InventoryAlert(String warehouse, String item, int remaining, String reorder) {}
    public record FulfillmentStage(String label, long count, String detail) {}
    public record AnalyticsItem(String label, int value, String amount) {}
    public record CustomerSegment(String name, int share, String insight) {}
    public record RevenueItem(String stream, String amount, String delta) {}
    public record ReviewItem(String customer, int rating, String comment, String action, String tone) {}
}
