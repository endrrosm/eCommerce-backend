package com.ecommerce.backend.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ecommerce.backend.DTO.response.CorporateDashboardResponse;
import com.ecommerce.backend.Entity.Category;
import com.ecommerce.backend.Entity.Order;
import com.ecommerce.backend.Entity.OrderItem;
import com.ecommerce.backend.Entity.Review;
import com.ecommerce.backend.Entity.Store;
import com.ecommerce.backend.Entity.User;
import com.ecommerce.backend.Product;
import com.ecommerce.backend.repository.CategoryRepository;
import com.ecommerce.backend.repository.OrderRepository;
import com.ecommerce.backend.repository.ProductRepository;
import com.ecommerce.backend.repository.ReviewRepository;
import com.ecommerce.backend.repository.StoreRepository;
import com.ecommerce.backend.repository.UserRepository;
import com.ecommerce.backend.enums.OrderStatus;

@Service
public class CorporateDashboardService {
    private static final Set<OrderStatus> SUCCESS_STATUSES = Set.of(OrderStatus.SHIPPED, OrderStatus.DELIVERED);

    private final ProductRepository productRepository;
    private final OrderRepository orderRepository;
    private final ReviewRepository reviewRepository;
    private final UserRepository userRepository;
    private final CategoryRepository categoryRepository;
    private final StoreRepository storeRepository;

    public CorporateDashboardService(
        ProductRepository productRepository,
        OrderRepository orderRepository,
        ReviewRepository reviewRepository,
        UserRepository userRepository,
        CategoryRepository categoryRepository,
        StoreRepository storeRepository
    ) {
        this.productRepository = productRepository;
        this.orderRepository = orderRepository;
        this.reviewRepository = reviewRepository;
        this.userRepository = userRepository;
        this.categoryRepository = categoryRepository;
        this.storeRepository = storeRepository;
    }

    @Transactional(readOnly = true)
    public CorporateDashboardResponse buildDashboard(Long userId, String range) {
        TimeRange timeRange = TimeRange.from(range);
        Long storeId = resolveStoreId(userId);
        if (storeId == null) {
            return new CorporateDashboardResponse(
                null,
                "USD",
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of()
            );
        }
        List<Product> products = productRepository.findByStoreId(storeId);
        List<Order> allOrders = orderRepository.findDistinctByItemStoreIdOrderByCreatedAtDesc(storeId);
        List<Order> rangeOrders = filterOrdersByRange(allOrders, timeRange.currentStart());
        List<Order> previousOrders = filterOrdersBetween(allOrders, timeRange.previousStart(), timeRange.currentStart());

        Map<Long, String> categoryLookup = categoryRepository.findAll().stream()
            .collect(Collectors.toMap(Category::getId, Category::getName));
        Map<Long, Product> productLookup = products.stream()
            .collect(Collectors.toMap(Product::getId, Function.identity()));

        List<Long> productIds = products.stream().map(Product::getId).toList();
        List<Review> reviews = productIds.isEmpty()
            ? List.of()
            : reviewRepository.findByProductIdInOrderByCreatedAtDesc(productIds);
        Map<Long, User> userLookup = userRepository.findAllById(
            reviews.stream().map(Review::getUserId).filter(Objects::nonNull).distinct().toList()
        ).stream().collect(Collectors.toMap(User::getUserId, Function.identity()));

        String currency = detectCurrency(products, rangeOrders);
        return new CorporateDashboardResponse(
            storeId,
            currency,
            buildKpis(storeId, products, rangeOrders, previousOrders, reviews, currency),
            buildCatalogItems(products, categoryLookup, currency),
            buildInventoryAlerts(products, storeId),
            buildFulfillmentStages(rangeOrders),
            buildAnalytics(storeId, rangeOrders, currency),
            buildCustomerSegments(storeId, allOrders, rangeOrders),
            buildRevenueBreakdown(storeId, rangeOrders, productLookup, categoryLookup, previousOrders, currency),
            buildReviews(reviews, userLookup, productLookup)
        );
    }

    private Long resolveStoreId(Long userId) {
        if (userId == null) {
            return null;
        }

        return storeRepository.findByOwnerId(userId)
            .map(Store::getId)
            .orElse(null);
    }

    private List<CorporateDashboardResponse.KpiMetric> buildKpis(
        Long storeId,
        List<Product> products,
        List<Order> rangeOrders,
        List<Order> previousOrders,
        List<Review> reviews,
        String currency
    ) {
        double currentRevenue = sumOrderTotals(rangeOrders, storeId);
        double previousRevenue = sumOrderTotals(previousOrders, storeId);
        long fulfilledNow = rangeOrders.stream().filter(order -> SUCCESS_STATUSES.contains(order.getStatusEnum())).count();
        long fulfilledBefore = previousOrders.stream().filter(order -> SUCCESS_STATUSES.contains(order.getStatusEnum())).count();
        long lowStock = products.stream().filter(this::isLowStock).count();
        double averageRating = reviews.stream()
            .map(Review::getStarRating)
            .filter(Objects::nonNull)
            .mapToInt(Integer::intValue)
            .average()
            .orElse(0);

        return List.of(
            new CorporateDashboardResponse.KpiMetric(
                "Gross Revenue",
                currentRevenue,
                formatMoney(currentRevenue, currency),
                formatChange(currentRevenue, previousRevenue, "%"),
                toneForTrend(currentRevenue - previousRevenue, false),
                "bi-graph-up-arrow"
            ),
            new CorporateDashboardResponse.KpiMetric(
                "Orders Fulfilled",
                fulfilledNow,
                String.valueOf(fulfilledNow),
                formatChange(fulfilledNow, fulfilledBefore, "%"),
                toneForTrend(fulfilledNow - fulfilledBefore, false),
                "bi-box-seam"
            ),
            new CorporateDashboardResponse.KpiMetric(
                "Low Stock Alerts",
                lowStock,
                String.valueOf(lowStock),
                deltaCountText(lowStock - estimatePreviousLowStock(products)),
                toneForTrend(lowStock, true),
                "bi-exclamation-triangle"
            ),
            new CorporateDashboardResponse.KpiMetric(
                "Review Score",
                round(averageRating),
                String.format(Locale.US, "%.1f/5", averageRating),
                reviews.isEmpty() ? "No reviews yet" : reviews.size() + " reviews",
                reviews.isEmpty() ? "secondary" : "info",
                "bi-stars"
            )
        );
    }

    private List<CorporateDashboardResponse.CatalogItem> buildCatalogItems(
        List<Product> products,
        Map<Long, String> categoryLookup,
        String currency
    ) {
        return products.stream()
            .sorted(Comparator.comparing(Product::getUpdatedAt, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(Product::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
            .limit(8)
            .map(product -> new CorporateDashboardResponse.CatalogItem(
                product.getName(),
                safe(product.getSku()),
                categoryLookup.getOrDefault(product.getCategoryId(), "Uncategorized"),
                safeInt(product.getStockQuantity()),
                formatMoney(number(product.getPrice()), currency),
                resolveProductStatus(product)
            ))
            .toList();
    }

    private List<CorporateDashboardResponse.InventoryAlert> buildInventoryAlerts(List<Product> products, Long storeId) {
        return products.stream()
            .filter(this::isLowStock)
            .sorted(Comparator.comparing(Product::getStockQuantity, Comparator.nullsLast(Integer::compareTo)))
            .limit(6)
            .map(product -> new CorporateDashboardResponse.InventoryAlert(
                "Store #" + storeId,
                product.getName(),
                safeInt(product.getStockQuantity()),
                buildRestockMessage(product)
            ))
            .toList();
    }

    private List<CorporateDashboardResponse.FulfillmentStage> buildFulfillmentStages(List<Order> orders) {
        return List.of(
            stage("New Orders", orders, "PENDING", "Awaiting confirmation"),
            stage("Processing", orders, "PROCESSING", "Operational review in progress"),
            stage("Shipped", orders, "SHIPPED", "Already dispatched"),
            stage("Delivered", orders, "DELIVERED", "Completed successfully")
        );
    }

    private CorporateDashboardResponse.FulfillmentStage stage(
        String label,
        List<Order> orders,
        String status,
        String detail
    ) {
        long count = orders.stream()
            .filter(order -> order.getStatusEnum() != null && status.equals(order.getStatusEnum().name()))
            .count();
        return new CorporateDashboardResponse.FulfillmentStage(label, count, detail);
    }

    private List<CorporateDashboardResponse.AnalyticsItem> buildAnalytics(Long storeId, List<Order> orders, String currency) {
        List<StatusBucket> buckets = List.of(
            new StatusBucket("Paid Orders", "PAID", true),
            new StatusBucket("Pending Payment", "PENDING", true),
            new StatusBucket("Shipped Orders", "SHIPPED", false),
            new StatusBucket("Delivered Orders", "DELIVERED", false)
        );

        long maxCount = Math.max(1, buckets.stream().mapToLong(bucket -> countOrders(orders, bucket)).max().orElse(1));

        return buckets.stream()
            .map(bucket -> {
                long count = countOrders(orders, bucket);
                double amount = sumOrders(storeId, orders, bucket);
                int value = (int) Math.min(100, Math.round((count * 100.0) / maxCount));
                return new CorporateDashboardResponse.AnalyticsItem(bucket.label(), value, formatMoney(amount, currency));
            })
            .toList();
    }

    private List<CorporateDashboardResponse.CustomerSegment> buildCustomerSegments(Long storeId, List<Order> allOrders, List<Order> rangeOrders) {
        Map<String, CustomerStats> allCustomerStats = buildCustomerStats(storeId, allOrders);
        if (allCustomerStats.isEmpty()) {
            return List.of();
        }

        Map<String, CustomerStats> rangeCustomerStats = buildCustomerStats(storeId, rangeOrders);
        int totalCustomers = Math.max(1, rangeCustomerStats.size());
        double averageSpend = allCustomerStats.values().stream().mapToDouble(CustomerStats::spend).average().orElse(0);

        long highValue = rangeCustomerStats.values().stream().filter(stats -> stats.spend() >= averageSpend && stats.spend() > 0).count();
        long repeat = rangeCustomerStats.values().stream().filter(stats -> stats.orders() >= 2).count();
        long newCustomers = rangeCustomerStats.entrySet().stream()
            .filter(entry -> {
                CustomerStats allStats = allCustomerStats.get(entry.getKey());
                return allStats != null && allStats.orders() == entry.getValue().orders();
            })
            .count();
        long occasional = Math.max(0, totalCustomers - Math.max(highValue, 0) - Math.max(repeat - highValue, 0));

        List<CorporateDashboardResponse.CustomerSegment> segments = new ArrayList<>();
        segments.add(new CorporateDashboardResponse.CustomerSegment(
            "High Value Customers",
            percentage(highValue, totalCustomers),
            "Spend above store average during the selected range."
        ));
        segments.add(new CorporateDashboardResponse.CustomerSegment(
            "Repeat Buyers",
            percentage(Math.max(0, repeat - highValue), totalCustomers),
            "Placed at least two orders in the selected range."
        ));
        segments.add(new CorporateDashboardResponse.CustomerSegment(
            "New Customers",
            percentage(newCustomers, totalCustomers),
            "First observed orders are inside this period."
        ));
        segments.add(new CorporateDashboardResponse.CustomerSegment(
            "Occasional Buyers",
            percentage(occasional, totalCustomers),
            "Single-order customers with moderate basket sizes."
        ));
        return segments;
    }

    private List<CorporateDashboardResponse.RevenueItem> buildRevenueBreakdown(
        Long storeId,
        List<Order> rangeOrders,
        Map<Long, Product> productLookup,
        Map<Long, String> categoryLookup,
        List<Order> previousOrders,
        String currency
    ) {
        Map<String, Double> currentByCategory = revenueByCategory(storeId, rangeOrders, productLookup, categoryLookup);
        Map<String, Double> previousByCategory = revenueByCategory(storeId, previousOrders, productLookup, categoryLookup);

        return currentByCategory.entrySet().stream()
            .sorted(Map.Entry.<String, Double>comparingByValue().reversed())
            .limit(6)
            .map(entry -> new CorporateDashboardResponse.RevenueItem(
                entry.getKey(),
                formatMoney(entry.getValue(), currency),
                formatChange(entry.getValue(), previousByCategory.getOrDefault(entry.getKey(), 0.0), "%")
            ))
            .toList();
    }

    private List<CorporateDashboardResponse.ReviewItem> buildReviews(
        List<Review> reviews,
        Map<Long, User> userLookup,
        Map<Long, Product> productLookup
    ) {
        return reviews.stream()
            .limit(6)
            .map(review -> {
                User user = userLookup.get(review.getUserId());
                Product product = productLookup.get(review.getProductId());
                int rating = review.getStarRating() == null ? 0 : review.getStarRating();
                return new CorporateDashboardResponse.ReviewItem(
                    user == null ? "Anonymous Customer" : fullName(user),
                    rating,
                    review.getComment() == null || review.getComment().isBlank()
                        ? "No written comment provided."
                        : review.getComment(),
                    buildReviewAction(rating, product),
                    reviewTone(rating)
                );
            })
            .toList();
    }

    private Map<String, Double> revenueByCategory(
        Long storeId,
        List<Order> orders,
        Map<Long, Product> productLookup,
        Map<Long, String> categoryLookup
    ) {
        Map<String, Double> totals = new HashMap<>();

        for (Order order : orders) {
            for (OrderItem item : itemsForStore(order, storeId)) {
                Product product = productLookup.get(item.getProductId());
                String category = product == null
                    ? "Uncategorized"
                    : categoryLookup.getOrDefault(product.getCategoryId(), "Uncategorized");
                totals.merge(category, number(item.getLineTotal()), Double::sum);
            }
        }

        if (totals.isEmpty()) {
            totals.put("No Revenue Yet", 0.0);
        }

        return totals;
    }

    private Map<String, CustomerStats> buildCustomerStats(Long storeId, List<Order> orders) {
        Map<String, List<Order>> byCustomer = orders.stream()
            .filter(order -> order.getUserId() != null)
            .collect(Collectors.groupingBy(order -> "USER_ID:" + order.getUserId()));

        Map<String, CustomerStats> stats = new LinkedHashMap<>();
        for (Map.Entry<String, List<Order>> entry : byCustomer.entrySet()) {
            double spend = entry.getValue().stream().mapToDouble(order -> sumOrderTotalForStore(order, storeId)).sum();
            stats.put(entry.getKey(), new CustomerStats(entry.getValue().size(), spend));
        }
        return stats;
    }

    private long countOrders(List<Order> orders, StatusBucket bucket) {
        return orders.stream().filter(order -> bucket.matches(order)).count();
    }

    private double sumOrders(Long storeId, List<Order> orders, StatusBucket bucket) {
        return orders.stream()
            .filter(order -> bucket.matches(order))
            .mapToDouble(order -> sumOrderTotalForStore(order, storeId))
            .sum();
    }

    private List<Order> filterOrdersByRange(List<Order> orders, LocalDateTime start) {
        return orders.stream()
            .filter(order -> order.getCreatedAt() != null && !order.getCreatedAt().isBefore(start))
            .toList();
    }

    private List<Order> filterOrdersBetween(List<Order> orders, LocalDateTime start, LocalDateTime endExclusive) {
        return orders.stream()
            .filter(order -> order.getCreatedAt() != null
                && !order.getCreatedAt().isBefore(start)
                && order.getCreatedAt().isBefore(endExclusive))
            .toList();
    }

    private String detectCurrency(List<Product> products, List<Order> orders) {
        return products.stream()
            .map(Product::getCurrency)
            .filter(Objects::nonNull)
            .filter(currency -> !currency.isBlank())
            .findFirst()
            .or(() -> orders.stream().map(Order::getCurrency).filter(Objects::nonNull).filter(value -> !value.isBlank()).findFirst())
            .orElse("USD");
    }

    private double sumOrderTotals(List<Order> orders, Long storeId) {
        return orders.stream().mapToDouble(order -> sumOrderTotalForStore(order, storeId)).sum();
    }

    private int estimatePreviousLowStock(List<Product> products) {
        return (int) products.stream()
            .filter(product -> safeInt(product.getStockQuantity()) <= safeInt(product.getLowStockThreshold()) + 5)
            .count();
    }

    private boolean isLowStock(Product product) {
        return safeInt(product.getStockQuantity()) <= Math.max(1, safeInt(product.getLowStockThreshold()));
    }

    private String resolveProductStatus(Product product) {
        if (Boolean.FALSE.equals(product.getIsActive())) {
            return "Inactive";
        }

        if (isLowStock(product)) {
            return "Low Stock";
        }

        return "Active";
    }

    private String buildRestockMessage(Product product) {
        int thresholdGap = Math.max(0, safeInt(product.getLowStockThreshold()) - safeInt(product.getStockQuantity()));
        if (thresholdGap == 0) {
            return "Monitor closely for the next replenishment cycle.";
        }

        return "Restock at least " + thresholdGap + " units to reach threshold.";
    }

    private String buildReviewAction(int rating, Product product) {
        String productName = product == null ? "this product" : product.getName();
        if (rating >= 4) {
            return "Acknowledge positive feedback for " + productName + ".";
        }

        if (rating == 3) {
            return "Follow up for improvement details on " + productName + ".";
        }

        return "Escalate service recovery for " + productName + ".";
    }

    private String reviewTone(int rating) {
        if (rating >= 4) {
            return "success";
        }

        if (rating == 3) {
            return "warning";
        }

        return "danger";
    }

    private String toneForTrend(double delta, boolean inverseGood) {
        if (delta == 0) {
            return "secondary";
        }

        boolean improved = inverseGood ? delta <= 0 : delta >= 0;
        return improved ? "success" : "warning";
    }

    private String formatChange(double current, double previous, String unitSuffix) {
        if (previous == 0) {
            return current == 0 ? "0" + unitSuffix : "New";
        }

        double delta = ((current - previous) / previous) * 100.0;
        return String.format(Locale.US, "%+.1f%s", delta, unitSuffix);
    }

    private String deltaCountText(double delta) {
        if (delta == 0) {
            return "No change";
        }

        return String.format(Locale.US, "%+.0f items", delta);
    }

    private String formatMoney(double amount, String currency) {
        return switch (normalize(currency)) {
            case "TRY" -> String.format(Locale.US, "₺%,.0f", amount);
            case "EUR" -> String.format(Locale.US, "€%,.0f", amount);
            default -> String.format(Locale.US, "$%,.0f", amount);
        };
    }

    private int percentage(long part, int total) {
        return (int) Math.round((part * 100.0) / Math.max(1, total));
    }

    private double number(Number value) {
        return value == null ? 0 : value.doubleValue();
    }

    private int safeInt(Integer value) {
        return value == null ? 0 : value;
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }

    private double round(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }

    private String fullName(User user) {
        String firstName = user.getFirstName() == null ? "" : user.getFirstName().trim();
        String lastName = user.getLastName() == null ? "" : user.getLastName().trim();
        String fullName = (firstName + " " + lastName).trim();
        return fullName.isBlank() ? user.getEmail() : fullName;
    }

    private List<OrderItem> safeItems(Collection<OrderItem> items) {
        return items == null ? List.of() : new ArrayList<>(items);
    }

    private List<OrderItem> itemsForStore(Order order, Long storeId) {
        return safeItems(order.getItems()).stream()
            .filter(item -> storeId == null || Objects.equals(item.getStoreId(), storeId))
            .toList();
    }

    private double sumOrderTotalForStore(Order order, Long storeId) {
        List<OrderItem> items = itemsForStore(order, storeId);
        if (items.isEmpty()) {
            return 0;
        }

        return items.stream().mapToDouble(item -> number(item.getLineTotal())).sum();
    }

    private record TimeRange(LocalDateTime currentStart, LocalDateTime previousStart) {
        static TimeRange from(String rawRange) {
            LocalDateTime now = LocalDateTime.now();
            LocalDateTime todayStart = now.toLocalDate().atStartOfDay();
            return switch ((rawRange == null ? "" : rawRange.trim().toUpperCase(Locale.ROOT))) {
                case "TODAY", "DAILY", "1_DAY", "1 DAY" -> new TimeRange(todayStart, todayStart.minusDays(1));
                case "7_DAYS", "7 DAYS", "WEEK", "WEEKLY", "1_WEEK", "1 WEEK" -> new TimeRange(now.minusDays(7), now.minusDays(14));
                case "30_DAYS", "30 DAYS", "MONTH", "MONTHLY" -> new TimeRange(now.minusDays(30), now.minusDays(60));
                case "6_MONTHS", "6 MONTHS", "HALF_YEAR", "180D" -> new TimeRange(now.minusMonths(6), now.minusMonths(12));
                case "1_YEAR", "1 YEAR", "12_MONTHS", "365D" -> new TimeRange(now.minusYears(1), now.minusYears(2));
                case "10_YEARS", "10 YEARS", "10_YEAR", "10 YEAR" -> new TimeRange(now.minusYears(10), now.minusYears(20));
                default -> new TimeRange(now.minusDays(30), now.minusDays(60));
            };
        }
    }

    private record StatusBucket(String label, String status, boolean paymentStatus) {
        boolean matches(Order order) {
            String source = paymentStatus
                ? (order.getPaymentStatus() == null ? "" : order.getPaymentStatus().name())
                : (order.getStatusEnum() == null ? "" : order.getStatusEnum().name());
            return status.equals(source);
        }
    }

    private record CustomerStats(int orders, double spend) {}
}
