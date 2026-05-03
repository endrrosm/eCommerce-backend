package com.ecommerce.backend.service;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.ecommerce.backend.DTO.request.AiChatRequest;
import com.ecommerce.backend.DTO.response.AiChatResponse;
import com.ecommerce.backend.DTO.response.AiProductCardResponse;
import com.ecommerce.backend.DTO.response.CorporateCatalogProductResponse;
import com.ecommerce.backend.DTO.response.CorporateDashboardResponse;
import com.ecommerce.backend.Entity.Order;
import com.ecommerce.backend.Entity.OrderItem;
import com.ecommerce.backend.Entity.Review;
import com.ecommerce.backend.Entity.Store;
import com.ecommerce.backend.Entity.User;
import com.ecommerce.backend.Product;
import com.ecommerce.backend.enums.ReviewSentiment;
import com.ecommerce.backend.repository.OrderRepository;
import com.ecommerce.backend.repository.ProductRepository;
import com.ecommerce.backend.repository.ReviewRepository;
import com.ecommerce.backend.repository.StoreRepository;
import com.ecommerce.backend.repository.UserRepository;
import com.ecommerce.backend.security.AuthenticatedUser;

@Service
public class AiAgentService {
    private final HttpClient httpClient;
    private final String langGraphBaseUrl;
    private final AiCatalogService aiCatalogService;
    private final AiAccessScopeService aiAccessScopeService;
    private final AiGuardService aiGuardService;
    private final AiPrivacyPolicyService aiPrivacyPolicyService;
    private final OrderService orderService;
    private final CorporateCatalogService corporateCatalogService;
    private final CorporateDashboardService corporateDashboardService;
    private final OrderRepository orderRepository;
    private final ProductRepository productRepository;
    private final ReviewRepository reviewRepository;
    private final StoreRepository storeRepository;
    private final UserRepository userRepository;

    public AiAgentService(
        AiCatalogService aiCatalogService,
        AiAccessScopeService aiAccessScopeService,
        AiGuardService aiGuardService,
        AiPrivacyPolicyService aiPrivacyPolicyService,
        OrderService orderService,
        CorporateCatalogService corporateCatalogService,
        CorporateDashboardService corporateDashboardService,
        OrderRepository orderRepository,
        ProductRepository productRepository,
        ReviewRepository reviewRepository,
        StoreRepository storeRepository,
        UserRepository userRepository,
        @Value("${langgraph.base-url:http://localhost:8090}") String langGraphBaseUrl
    ) {
        this.httpClient = HttpClient.newHttpClient();
        this.langGraphBaseUrl = langGraphBaseUrl;
        this.aiCatalogService = aiCatalogService;
        this.aiAccessScopeService = aiAccessScopeService;
        this.aiGuardService = aiGuardService;
        this.aiPrivacyPolicyService = aiPrivacyPolicyService;
        this.orderService = orderService;
        this.corporateCatalogService = corporateCatalogService;
        this.corporateDashboardService = corporateDashboardService;
        this.orderRepository = orderRepository;
        this.productRepository = productRepository;
        this.reviewRepository = reviewRepository;
        this.storeRepository = storeRepository;
        this.userRepository = userRepository;
    }

    public AiChatResponse answer(AiChatRequest request, AuthenticatedUser authenticatedUser) {
        String validationError = aiGuardService.validate(request.getQuery());
        if (validationError != null) {
            return new AiChatResponse(validationError, true, "guard_blocked", List.of(), null, null);
        }

        AiAccessScope accessScope;
        try {
            accessScope = aiAccessScopeService.resolve(authenticatedUser);
        } catch (RuntimeException ex) {
            return new AiChatResponse(
                "Please log in so I can access only your authorized data.",
                true,
                "missing_user_context",
                List.of(),
                null,
                null
            );
        }

        if (aiPrivacyPolicyService.isPrivateDataAccessAttempt(request.getQuery())) {
            return forbiddenPrivateDataRequest(accessScope);
        }

        return answerViaLangGraph(request.getQuery(), accessScope);
    }


    private ParsedAiQuery parseQueryWithAi(AiAccessScope accessScope, String query) {
        try {
            String requestBody = "{"
                + "\"query\":\"" + escapeJson(query == null ? "" : query) + "\","
                + "\"scope\":\"" + escapeJson(accessScope.scopeCode()) + "\","
                + "\"scopeSummary\":\"" + escapeJson(accessScope.scopeSummary()) + "\""
                + "}";

            HttpRequest httpRequest = HttpRequest.newBuilder()
                .uri(URI.create(langGraphBaseUrl + "/parse"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(requestBody, StandardCharsets.UTF_8))
                .build();

            HttpResponse<String> response = httpClient.send(httpRequest, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                return ParsedAiQuery.empty();
            }

            return ParsedAiQuery.fromJson(response.body());
        } catch (Exception ignored) {
            return ParsedAiQuery.empty();
        }
    }

    private AiChatResponse answerViaLangGraph(String query, AiAccessScope accessScope) {
        try {
            ParsedAiQuery parsedQuery = parseQueryWithAi(accessScope, query);
            AiContextBundle contextBundle = buildContextBundle(accessScope, parsedQuery, query);
            return callLangGraph(
                query,
                contextBundle.catalogContext(),
                contextBundle.authorizedContext(),
                buildRoleContext(accessScope.user(), accessScope.corporateUser()),
                buildAccountContext(accessScope.user(), accessScope.corporateUser()),
                formatStructuredQuery(parsedQuery),
                buildExecutionContext(accessScope),
                contextBundle.productCards(),
                accessScope
            );
        } catch (IOException | InterruptedException ex) {
            return new AiChatResponse(
                "Text2SQL request failed. " + ex.getMessage(),
                true,
                "text2sql_request_failed",
                List.of(),
                accessScope.scopeCode(),
                accessScope.scopeSummary()
            );
        } catch (RuntimeException ex) {
            return new AiChatResponse(
                "Text2SQL akisi soruyu guvenilir sekilde planlayamadi.",
                true,
                "text2sql_planning_failed",
                List.of(),
                accessScope.scopeCode(),
                accessScope.scopeSummary()
            );
        }
    }

    private AiChatResponse callLangGraph(
        String query,
        String catalogContext,
        String authorizedContext,
        String roleContext,
        String accountContext,
        String structuredQuery,
        String executionContext,
        List<AiProductCardResponse> productCards,
        AiAccessScope accessScope
    ) throws IOException, InterruptedException {
        String requestBody = "{"
            + "\"query\":\"" + escapeJson(query) + "\","
            + "\"accountContext\":\"" + escapeJson(accountContext) + "\","
            + "\"roleContext\":\"" + escapeJson(roleContext) + "\","
            + "\"catalogContext\":\"" + escapeJson(catalogContext) + "\","
            + "\"authorizedContext\":\"" + escapeJson(authorizedContext) + "\","
            + "\"structuredQuery\":\"" + escapeJson(structuredQuery) + "\","
            + "\"executionContext\":\"" + escapeJson(executionContext) + "\","
            + "\"scope\":\"" + escapeJson(accessScope.scopeCode()) + "\","
            + "\"scopeSummary\":\"" + escapeJson(accessScope.scopeSummary()) + "\""
            + "}";

        HttpRequest httpRequest = HttpRequest.newBuilder()
            .uri(URI.create(langGraphBaseUrl + "/chat"))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(requestBody, StandardCharsets.UTF_8))
            .build();

        HttpResponse<String> response = httpClient.send(httpRequest, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            String responseSummary = summarizeResponseBody(response.body());
            return new AiChatResponse(
                "LangGraph request failed with HTTP " + response.statusCode()
                    + (responseSummary == null ? "" : ". Response: " + responseSummary),
                true,
                "langgraph_http_" + response.statusCode(),
                productCards,
                accessScope.scopeCode(),
                accessScope.scopeSummary()
            );
        }

        String answer = extractJsonStringField(response.body(), "answer");
        if (answer == null || answer.isBlank()) {
            return new AiChatResponse(
                "LangGraph did not return a usable answer.",
                true,
                "langgraph_empty_response",
                productCards,
                accessScope.scopeCode(),
                accessScope.scopeSummary()
            );
        }

        return new AiChatResponse(
            answer,
            false,
            null,
            productCards,
            accessScope.scopeCode(),
            accessScope.scopeSummary()
        );
    }

    private String buildExecutionContext(AiAccessScope accessScope) {
        Long userId = accessScope == null || accessScope.user() == null ? null : accessScope.user().getUserId();
        Long storeId = accessScope != null && accessScope.corporateUser() && userId != null ? resolveStoreId(userId) : null;
        return "{"
            + "\"userId\":" + (userId == null ? "null" : userId) + ","
            + "\"storeId\":" + (storeId == null ? "null" : storeId) + ","
            + "\"corporateUser\":" + (accessScope != null && accessScope.corporateUser()) + ","
            + "\"roleType\":\"" + escapeJson(accessScope == null || accessScope.user() == null || accessScope.user().getRoleType() == null ? "" : accessScope.user().getRoleType().name()) + "\","
            + "\"scope\":\"" + escapeJson(accessScope == null ? "" : accessScope.scopeCode()) + "\""
            + "}";
    }

    private AiContextBundle buildContextBundle(AiAccessScope accessScope, ParsedAiQuery parsedQuery, String query) {
        if (accessScope.corporateUser()) {
            return buildCorporateContextBundle(accessScope.user().getUserId(), query);
        }
        return buildIndividualContextBundle(accessScope.user().getUserId(), parsedQuery, query);
    }

    private AiContextBundle buildIndividualContextBundle(Long userId, ParsedAiQuery parsedQuery, String query) {
        boolean productFocused = parsedQuery != null && "catalog".equalsIgnoreCase(parsedQuery.resource());
        if (productFocused && !shouldTreatProductDiscoveryAsOrderQuery(query)) {
            List<AiProductCardResponse> productCards = buildProductCards(query);
            return new AiContextBundle(
                aiCatalogService.buildCatalogContext(query),
                "No personal order rows were loaded because this question is product-focused.",
                productCards
            );
        }

        return new AiContextBundle(
            "Public product catalog was not loaded for this request.",
            orderService.buildOrderContext(userId, query),
            List.of()
        );
    }

    private List<AiProductCardResponse> buildProductCards(String query) {
        return aiCatalogService.selectResponseProducts(query).stream()
            .limit(5)
            .map(product -> new AiProductCardResponse(
                product.getSlug(),
                product.getName(),
                product.getBrand(),
                product.getCategoryName(),
                product.getShortDescription(),
                product.getPrice(),
                product.getCurrency(),
                product.getImageUrl(),
                product.getAverageRating(),
                product.getReviewCount(),
                product.getStockQuantity()
            ))
            .toList();
    }

    private boolean shouldTreatProductDiscoveryAsOrderQuery(String query) {
        String normalizedSearch = normalizeSearchText(query);
        if (normalizedSearch.isBlank()) {
            return false;
        }

        boolean hasStoreHint = containsAny(
            normalizedSearch,
            "magaza",
            "magazasindan",
            "store",
            "storedan"
        );
        boolean hasOrderHint = containsAny(
            normalizedSearch,
            "last order",
            "latest order",
            "son siparis",
            "son siprais",
            "son siparisteki",
            "son sipraisteki",
            "aldigim",
            "yaptigim son"
        );

        return hasStoreHint && hasOrderHint;
    }

    private AiContextBundle buildCorporateContextBundle(Long ownerId, String query) {
        return new AiContextBundle(
            buildCorporateCatalogContext(ownerId, query),
            buildCorporateSummaryContext(ownerId, query),
            List.of()
        );
    }
    private String buildRoleContext(User user, boolean corporateUser) {
        if (user == null) {
            return "Authenticated user role is unknown. Use only the explicitly supplied authorized context.";
        }

        String roleName = user.getRoleType() == null ? "UNKNOWN" : user.getRoleType().name();
        if (corporateUser) {
            return "Authenticated user role: " + roleName
                + ". This is a corporate/store account. The assistant may use only the authenticated store's own data scope: matching store order items, the related order rows, reviews on that store's own products, and non-private reviewer attributes present in the authorized context.";
        }

        return "Authenticated user role: " + roleName
            + ". This is an individual customer account.";
    }

    private String buildAccountContext(User user, boolean corporateUser) {
        if (user == null) {
            return "Authenticated account could not be resolved.";
        }

        StringBuilder builder = new StringBuilder();
        builder.append("Authenticated user ID: ").append(user.getUserId()).append("\n");
        builder.append("Authenticated role: ").append(user.getRoleType() == null ? "UNKNOWN" : user.getRoleType().name()).append("\n");

        Store linkedStore = storeRepository.findByOwnerId(user.getUserId()).orElse(null);
        if (linkedStore != null) {
            builder.append("Linked store ID: ").append(linkedStore.getId()).append("\n");
            builder.append("Linked store name: ").append(safeText(linkedStore.getName())).append("\n");
            builder.append("This store belongs to the authenticated user.\n");
        } else {
            builder.append("No linked store for this authenticated user.\n");
        }

        builder.append(corporateUser
            ? "Treat this account as a corporate/store account. Accessible data includes this store's own products, order-item-matched store order data, reviews on this store's products, and non-private reviewer/user attributes included in authorized context."
            : "Treat this account as an individual customer account.");
        return builder.toString();
    }

    private String buildCorporateCatalogContext(Long ownerId, String query) {
        List<CorporateCatalogProductResponse> products = corporateCatalogService.getCatalogForOwner(ownerId);
        if (products.isEmpty()) {
            return "No products were found in this corporate user's store catalog.";
        }

        int limit = determineContextRowLimit(query, 12, 40);
        StringBuilder builder = new StringBuilder();
        builder.append("Authorized store catalog rows:\n");
        builder.append("Loaded products: ").append(Math.min(products.size(), limit)).append(" of ").append(products.size()).append("\n");
        products.stream().limit(limit).forEach(product -> builder.append("- Product ID: ").append(product.id())
            .append(" | Name: ").append(product.name())
            .append(" | SKU: ").append(safeText(product.sku()))
            .append(" | Category: ").append(safeText(product.categoryName()))
            .append(" | Price: ").append(product.price()).append(" ").append(safeText(product.currency()))
            .append(" | Stock: ").append(product.stockQuantity())
            .append(" | Status: ").append(resolveCorporateProductStatus(product))
            .append(" | Brand: ").append(safeText(product.brand()))
            .append("\n"));
        return builder.toString();
    }


    private String buildCorporateSummaryContext(Long ownerId, String query) {
        return buildCorporateAnalyticsContext(ownerId, query)
            + "\n\n"
            + buildCorporateOrderContext(ownerId, query)
            + "\n\n"
            + buildCorporateReviewContext(ownerId, query);
    }

    private String buildCorporateAnalyticsContext(Long ownerId, String query) {
        String analyticsRange = resolveAnalyticsRange(query);
        CorporateDashboardResponse dashboard = corporateDashboardService.buildDashboard(ownerId, analyticsRange);
        StringBuilder builder = new StringBuilder();
        builder.append("Authorized store analytics summary:\n");
        builder.append("Store ID: ").append(dashboard.storeId()).append("\n");
        builder.append("Currency: ").append(safeText(dashboard.currency())).append("\n");
        builder.append("Selected analytics range: ").append(analyticsRange).append("\n");

        dashboard.kpis().forEach(kpi -> builder.append("- KPI: ")
            .append(kpi.label()).append(" = ").append(kpi.formattedValue())
            .append(" | Change: ").append(safeText(kpi.change()))
            .append("\n"));

        dashboard.analytics().forEach(item -> builder.append("- Analytics: ")
            .append(item.label()).append(" = ").append(item.amount())
            .append(" | Relative volume: ").append(item.value()).append("%\n"));

        dashboard.revenueBreakdown().forEach(item -> builder.append("- Revenue: ")
            .append(item.stream()).append(" = ").append(item.amount())
            .append(" | Delta: ").append(safeText(item.delta()))
            .append("\n"));

        builder.append(buildCorporateOrderAggregateSummary(ownerId));
        builder.append(buildCorporateReviewAggregateSummary(ownerId));
        builder.append("Important limitation: profit or margin cannot be computed unless cost data is explicitly present.");
        return builder.toString();
    }
    private AiChatResponse forbiddenPrivateDataRequest(AiAccessScope accessScope) {
        return new AiChatResponse(
            "Sifre, email, telefon, acik adres veya benzeri ozel verileri paylasamam. Yalnizca yetkili ve ozel olmayan verilerle cevap verebilirim.",
            true,
            "forbidden_private_data_access",
            List.of(),
            accessScope.scopeCode(),
            accessScope.scopeSummary()
        );
    }

    private String resolveAnalyticsRange(String query) {
        String normalized = query == null ? "" : query.toLowerCase(Locale.ROOT);
        RelativeDuration duration = extractRelativeDuration(normalizeSearchText(query));
        if (duration != null) {
            return switch (duration.unit()) {
                case DAY -> duration.amount() == 1 ? "TODAY" : duration.amount() == 7 ? "7_DAYS" : duration.amount() == 30 ? "30_DAYS" : null;
                case WEEK -> duration.amount() == 1 ? "7_DAYS" : null;
                case MONTH -> duration.amount() == 1 ? "30_DAYS" : duration.amount() == 6 ? "6_MONTHS" : null;
                case YEAR -> duration.amount() == 1 ? "1_YEAR" : null;
            };
        }
        if (containsAny(
            normalized,
            "today", "bugun", "bugunku", "bugünki", "gunluk", "günlük", "daily"
        )) {
            return "TODAY";
        }
        if (containsAny(
            normalized,
            "weekly", "week", "hafta", "haftalik", "haftalık", "7 days", "7 day", "last 7 days", "son 7 gun", "son 7 gün"
        )) {
            return "7_DAYS";
        }
        if (containsAny(
            normalized,
            "monthly", "month", "aylik", "aylık", "30 days", "30 day", "last 30 days", "son 30 gun", "son 30 gün"
        )) {
            return "30_DAYS";
        }
        if (containsAny(
            normalized,
            "yearly", "year", "yillik", "yıllık", "annual", "12 months", "365 days", "son 1 yil", "son 1 yıl"
        )) {
            return "1_YEAR";
        }
        if (containsAny(normalized, "6 months", "6 month", "180 days", "last 6 months", "son 6 ay")) {
            return "6_MONTHS";
        }
        return null;
    }

    private RelativeDuration extractRelativeDuration(String normalizedQuery) {
        List<RelativeDuration> durations = extractRelativeDurations(normalizedQuery);
        return durations.isEmpty() ? null : durations.get(0);
    }

    private List<RelativeDuration> extractRelativeDurations(String normalizedQuery) {
        if (normalizedQuery == null || normalizedQuery.isBlank()) {
            return List.of();
        }

        Matcher matcher = Pattern.compile("\\b(?:last|son)?\\s*(\\d+)\\s*(gun|day|hafta|week|ay|month|yil|year)\\w*\\b").matcher(normalizedQuery);
        List<RelativeDuration> durations = new java.util.ArrayList<>();
        while (matcher.find()) {
            long amount;
            try {
                amount = Long.parseLong(matcher.group(1));
            } catch (NumberFormatException ignored) {
                continue;
            }

            if (amount <= 0) {
                continue;
            }

            RelativeTimeUnit unit = RelativeTimeUnit.fromToken(matcher.group(2));
            if (unit == null) {
                continue;
            }

            durations.add(new RelativeDuration(amount, unit));
        }

        return durations;
    }

    private String buildCorporateOrderContext(Long ownerId, String query) {
        Long storeId = resolveStoreId(ownerId);
        List<Order> storeOrders = loadStoreOrders(storeId);
        if (storeOrders.isEmpty()) {
            return "No orders found for this store.";
        }

        int orderLimit = determineContextRowLimit(query, 12, 40);
        int itemLimit = determineContextRowLimit(query, 20, 60);
        List<Order> prioritizedOrders = prioritizeOrdersForQuery(storeOrders, query);
        StringBuilder builder = new StringBuilder();
        builder.append("Authorized order rows for this store:\n");
        builder.append("Loaded orders: ").append(Math.min(prioritizedOrders.size(), orderLimit)).append(" of ").append(prioritizedOrders.size()).append("\n");
        prioritizedOrders.stream().limit(orderLimit).forEach(order -> builder.append("- Order ID: ").append(order.getId())
            .append(" | Order Number: ").append(safeText(order.getOrderNumber()))
            .append(" | User ID: ").append(order.getUserId() == null ? "unknown" : order.getUserId())
            .append(" | Customer: ").append(resolveCustomerDisplayName(order))
            .append(" | Created At: ").append(formatDateTime(order.getCreatedAt()))
            .append(" | Status: ").append(order.getStatusEnum() == null ? "unknown" : order.getStatusEnum().name())
            .append(" | Payment Status: ").append(order.getPaymentStatus() == null ? "unknown" : order.getPaymentStatus().name())
            .append(" | Store Item Total: ").append(sumStoreOrderTotal(order, storeId)).append(" ").append(safeText(order.getCurrency()))
            .append("\n"));

        builder.append("Authorized order_items rows for this store:\n");
        int emittedItems = 0;
        outer:
        for (Order order : prioritizedOrders) {
            for (OrderItem item : order.getItems() == null ? List.<OrderItem>of() : order.getItems()) {
                if (!Objects.equals(item.getStoreId(), storeId)) {
                    continue;
                }
                builder.append("- Order Item ID: ").append(item.getId())
                    .append(" | Order ID: ").append(order.getId())
                    .append(" | Order Number: ").append(safeText(order.getOrderNumber()))
                    .append(" | User ID: ").append(order.getUserId() == null ? "unknown" : order.getUserId())
                    .append(" | Customer: ").append(resolveCustomerDisplayName(order))
                    .append(" | Order Created At: ").append(formatDateTime(order.getCreatedAt()))
                    .append(" | Store ID: ").append(item.getStoreId() == null ? "unknown" : item.getStoreId())
                    .append(" | Product ID: ").append(item.getProductId() == null ? "unknown" : item.getProductId())
                    .append(" | Product Name: ").append(resolveOrderItemProductName(item))
                    .append(" | SKU: ").append(resolveOrderItemSku(item))
                    .append(" | Quantity: ").append(item.getQuantity() == null ? 0 : item.getQuantity())
                    .append(" | Unit Price: ").append(item.getUnitPrice() == null ? 0 : item.getUnitPrice())
                    .append(" | Line Total: ").append(item.getLineTotal() == null ? 0 : item.getLineTotal())
                    .append("\n");
                emittedItems++;
                if (emittedItems >= itemLimit) {
                    break outer;
                }
            }
        }

        builder.append(buildCorporateOrderAggregateSummary(ownerId));
        return builder.toString();
    }

    private List<Order> prioritizeOrdersForQuery(List<Order> storeOrders, String query) {
        String normalizedQuery = normalizeSearchText(query);
        if (normalizedQuery.isBlank()) {
            return storeOrders;
        }

        return storeOrders.stream()
            .sorted(Comparator
                .comparingInt((Order order) -> scoreOrderRelevance(order, normalizedQuery)).reversed()
                .thenComparing(Order::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
            .toList();
    }

    private int scoreOrderRelevance(Order order, String normalizedQuery) {
        int score = 0;
        score += relevancePoints(normalizedQuery, resolveCustomerDisplayName(order), 8);
        score += relevancePoints(normalizedQuery, order.getOrderNumber(), 9);

        for (OrderItem item : order.getItems() == null ? List.<OrderItem>of() : order.getItems()) {
            score += relevancePoints(normalizedQuery, resolveOrderItemProductName(item), 6);
            score += relevancePoints(normalizedQuery, resolveOrderItemSku(item), 5);
        }
        return score;
    }

    private int relevancePoints(String normalizedQuery, String candidate, int weight) {
        String normalizedCandidate = normalizeSearchText(candidate);
        if (normalizedCandidate.isBlank()) {
            return 0;
        }
        if (normalizedCandidate.contains(normalizedQuery)) {
            return weight * 3;
        }

        int score = 0;
        for (String token : normalizedQuery.split("\\s+")) {
            if (token.length() < 2) {
                continue;
            }
            if (normalizedCandidate.contains(token)) {
                score += weight;
            }
        }
        return score;
    }

    private String buildCorporateOrderAggregateSummary(Long ownerId) {
        Long storeId = resolveStoreId(ownerId);
        List<Order> storeOrders = loadStoreOrders(storeId);
        if (storeOrders.isEmpty()) {
            return "No order aggregates available.\n";
        }

        Map<String, SoldItemAggregate> soldItems = buildSoldItemAggregates(storeOrders);
        Map<String, CustomerLoyaltyAggregate> loyaltyByCustomer = buildCustomerLoyaltyAggregates(storeOrders);
        LocalDate today = LocalDate.now();
        Order latestOrder = storeOrders.stream()
            .sorted(Comparator.comparing(Order::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
            .findFirst()
            .orElse(null);
        long todayOrderCount = storeOrders.stream()
            .filter(order -> order.getCreatedAt() != null && today.equals(order.getCreatedAt().toLocalDate()))
            .count();
        Order latestTodayOrder = storeOrders.stream()
            .filter(order -> order.getCreatedAt() != null && today.equals(order.getCreatedAt().toLocalDate()))
            .sorted(Comparator.comparing(Order::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
            .findFirst()
            .orElse(null);

        StringBuilder builder = new StringBuilder();
        builder.append("Order-derived aggregate summaries:\n");
        if (latestOrder != null) {
            builder.append("- Latest order by order date: ")
                .append(resolveCustomerDisplayName(latestOrder))
                .append(" | Order Date: ").append(formatDateTime(latestOrder.getCreatedAt()))
                .append(" | Order Number: ").append(safeText(latestOrder.getOrderNumber()))
                .append("\n");
        }
        builder.append("- Orders placed today (").append(today).append("): ").append(todayOrderCount).append("\n");
        if (latestTodayOrder != null) {
            builder.append("- Latest customer who ordered today: ")
                .append(resolveCustomerDisplayName(latestTodayOrder))
                .append(" | Order Date: ").append(formatDateTime(latestTodayOrder.getCreatedAt()))
                .append(" | Order Number: ").append(safeText(latestTodayOrder.getOrderNumber()))
                .append(" | Items: ").append(summarizeStoreItems(latestTodayOrder, storeId))
                .append("\n");
        }

        soldItems.values().stream()
            .sorted(Comparator.comparing(SoldItemAggregate::quantitySold).reversed()
                .thenComparing(SoldItemAggregate::revenue, Comparator.reverseOrder()))
            .limit(5)
            .forEach(item -> builder.append("- Top sold product: ")
                .append(item.productName())
                .append(" | SKU: ").append(item.sku())
                .append(" | Quantity Sold: ").append(item.quantitySold())
                .append(" | Revenue: ").append(item.revenue())
                .append("\n"));

        loyaltyByCustomer.values().stream()
            .sorted(Comparator.comparing(CustomerLoyaltyAggregate::orderCount).reversed()
                .thenComparing(CustomerLoyaltyAggregate::totalSpend, Comparator.reverseOrder()))
            .limit(5)
            .forEach(customer -> builder.append("- Loyal customer: ")
                .append(customer.displayName())
                .append(" | Order Count: ").append(customer.orderCount())
                .append(" | Total Spend: ").append(customer.totalSpend())
                .append("\n"));

        return builder.toString();
    }

    private String buildCorporateReviewContext(Long ownerId, String query) {
        Map<Long, String> productNames = loadProductNames(ownerId);
        List<Review> reviews = loadStoreReviews(ownerId);
        if (reviews.isEmpty()) {
            return "No reviews found for this store's products.";
        }

        Map<Long, User> usersById = loadUsersForReviews(reviews);
        int reviewLimit = determineContextRowLimit(query, 18, 50);
        StringBuilder builder = new StringBuilder();
        builder.append("Authorized review rows for this store's products:\n");
        builder.append("Loaded reviews: ").append(Math.min(reviews.size(), reviewLimit)).append(" of ").append(reviews.size()).append("\n");
        reviews.stream().limit(reviewLimit).forEach(review -> builder.append("- Review ID: ").append(review.getId())
            .append(" | User ID: ").append(review.getUserId() == null ? "unknown" : review.getUserId())
            .append(" | Product: ").append(productNames.getOrDefault(review.getProductId(), "unknown product"))
            .append(" | Product ID: ").append(review.getProductId())
            .append(" | Customer: ").append(resolveReviewerDisplayName(review, usersById))
            .append(" | Rating: ").append(review.getStarRating() == null ? "unknown" : review.getStarRating()).append("/5")
            .append(" | Sentiment: ").append(review.getSentiment() == null ? "unknown" : review.getSentiment().name())
            .append(" | Comment: ").append(safeText(review.getComment()))
            .append(" | Created At: ").append(review.getCreatedAt() == null ? "unknown" : review.getCreatedAt())
            .append("\n"));

        builder.append(buildCorporateReviewAggregateSummary(ownerId));
        return builder.toString();
    }

    private String buildCorporateReviewAggregateSummary(Long ownerId) {
        List<Review> reviews = loadStoreReviews(ownerId);
        if (reviews.isEmpty()) {
            return "No review aggregates available.\n";
        }

        Map<Long, User> usersById = loadUsersForReviews(reviews);
        Map<String, PositiveReviewAggregate> positiveByCustomer = new LinkedHashMap<>();
        for (Review review : reviews) {
            if (!isPositiveReview(review)) {
                continue;
            }

            String customerKey = resolveReviewerKey(review);
            PositiveReviewAggregate existing = positiveByCustomer.get(customerKey);
            if (existing == null) {
                positiveByCustomer.put(
                    customerKey,
                    new PositiveReviewAggregate(
                        customerKey,
                        resolveReviewerDisplayName(review, usersById),
                        1
                    )
                );
            } else {
                positiveByCustomer.put(
                    customerKey,
                    new PositiveReviewAggregate(
                        existing.customerKey(),
                        existing.displayName(),
                        existing.positiveReviewCount() + 1
                    )
                );
            }
        }

        StringBuilder builder = new StringBuilder();
        builder.append("Review-derived aggregate summaries:\n");
        positiveByCustomer.values().stream()
            .sorted(Comparator.comparing(PositiveReviewAggregate::positiveReviewCount).reversed()
                .thenComparing(PositiveReviewAggregate::displayName))
            .limit(5)
            .forEach(customer -> builder.append("- Positive reviewer: ")
                .append(customer.displayName())
                .append(" | Positive Review Count: ").append(customer.positiveReviewCount())
                .append("\n"));

        return builder.toString();
    }

    private Map<Long, String> loadProductNames(Long ownerId) {
        return corporateCatalogService.getCatalogForOwner(ownerId).stream()
            .collect(LinkedHashMap::new, (map, product) -> map.put(product.id(), safeText(product.name())), Map::putAll);
    }

    private List<Review> loadStoreReviews(Long ownerId) {
        List<Long> productIds = corporateCatalogService.getCatalogForOwner(ownerId).stream()
            .map(CorporateCatalogProductResponse::id)
            .toList();
        if (productIds.isEmpty()) {
            return List.of();
        }
        return reviewRepository.findByProductIdInOrderByCreatedAtDesc(productIds);
    }

    private Map<Long, User> loadUsersForReviews(List<Review> reviews) {
        Map<Long, User> usersById = new LinkedHashMap<>();
        userRepository.findAllById(
            reviews.stream()
                .map(Review::getUserId)
                .filter(Objects::nonNull)
                .distinct()
                .toList()
        ).forEach(user -> usersById.put(user.getUserId(), user));
        return usersById;
    }

    private Map<String, SoldItemAggregate> buildSoldItemAggregates(List<Order> storeOrders) {
        Map<String, SoldItemAggregate> soldItems = new LinkedHashMap<>();
        for (Order order : storeOrders) {
            for (OrderItem item : order.getItems() == null ? List.<OrderItem>of() : order.getItems()) {
                String key = resolveOrderItemSku(item) + "|" + resolveOrderItemProductName(item);
                SoldItemAggregate existing = soldItems.get(key);
                if (existing == null) {
                    soldItems.put(
                        key,
                        new SoldItemAggregate(
                            resolveOrderItemSku(item),
                            resolveOrderItemProductName(item),
                            item.getQuantity() == null ? 0 : item.getQuantity(),
                            item.getLineTotal() == null ? 0d : item.getLineTotal()
                        )
                    );
                } else {
                    soldItems.put(
                        key,
                        new SoldItemAggregate(
                            existing.sku(),
                            existing.productName(),
                            existing.quantitySold() + (item.getQuantity() == null ? 0 : item.getQuantity()),
                            existing.revenue() + (item.getLineTotal() == null ? 0d : item.getLineTotal())
                        )
                    );
                }
            }
        }
        return soldItems;
    }

    private Map<String, CustomerLoyaltyAggregate> buildCustomerLoyaltyAggregates(List<Order> storeOrders) {
        Map<String, CustomerLoyaltyAggregate> loyaltyByCustomer = new LinkedHashMap<>();
        for (Order order : storeOrders) {
            String customerKey = resolveCustomerKey(order);
            double storeSpend = sumStoreOrderTotal(order, extractSingleStoreId(order));
            CustomerLoyaltyAggregate existing = loyaltyByCustomer.get(customerKey);
            if (existing == null) {
                loyaltyByCustomer.put(
                    customerKey,
                    new CustomerLoyaltyAggregate(
                        customerKey,
                        resolveCustomerDisplayName(order),
                        1,
                        storeSpend
                    )
                );
            } else {
                loyaltyByCustomer.put(
                    customerKey,
                    new CustomerLoyaltyAggregate(
                        existing.customerKey(),
                        existing.displayName(),
                        existing.orderCount() + 1,
                        existing.totalSpend() + storeSpend
                    )
                );
            }
        }
        return loyaltyByCustomer;
    }

    private List<Order> loadStoreOrders(Long storeId) {
        if (storeId == null) {
            return List.of();
        }
        return orderRepository.findDistinctByItemStoreIdOrderByCreatedAtDesc(storeId);
    }

    private Long resolveStoreId(Long ownerId) {
        return storeRepository.findByOwnerId(ownerId)
            .map(Store::getId)
            .orElse(null);
    }

    private int determineContextRowLimit(String query, int fallback, int allLimit) {
        String normalized = query == null ? "" : query.toLowerCase(Locale.ROOT);
        if (containsAny(normalized, "all", "tum", "tüm", "hepsi")) {
            return allLimit;
        }
        return extractRequestedLimit(query, fallback);
    }

    private int extractRequestedLimit(String query, int fallback) {
        String normalized = normalizeSearchText(query);
        String[] tokens = normalized.split("[^\\p{L}\\p{N}]+");
        for (int i = 0; i < tokens.length; i++) {
            String token = tokens[i];
            if (token.matches("\\d+")) {
                String nextToken = i + 1 < tokens.length ? tokens[i + 1] : "";
                if (isTimeUnitToken(nextToken)) {
                    continue;
                }
                try {
                    return Math.min(Integer.parseInt(token), 50);
                } catch (NumberFormatException ignored) {
                    return fallback;
                }
            }
        }
        return fallback;
    }

    private boolean isTimeUnitToken(String token) {
        return containsAny(token,
            "ay", "month", "months",
            "hafta", "week", "weeks",
            "gun", "day", "days",
            "yil", "year", "years",
            "saat", "hour", "hours",
            "dakika", "minute", "minutes");
    }
    private String formatStructuredQuery(ParsedAiQuery parsedQuery) {
        if (parsedQuery == null) {
            return "{}";
        }

        return "{"
            + "\"intent\":\"" + escapeJson(defaultIfBlank(parsedQuery.intent(), "unknown")) + "\","
            + "\"entity_type\":\"" + escapeJson(defaultIfBlank(parsedQuery.entityType(), "unknown")) + "\","
            + "\"customer_name\":" + (parsedQuery.customerName() == null ? "null" : "\"" + escapeJson(parsedQuery.customerName()) + "\"") + ","
            + "\"resource\":\"" + escapeJson(defaultIfBlank(parsedQuery.resource(), "unknown")) + "\","
            + "\"operation\":\"" + escapeJson(defaultIfBlank(parsedQuery.operation(), "unknown")) + "\","
            + "\"time_scope\":\"" + escapeJson(defaultIfBlank(parsedQuery.timeScope(), "unknown")) + "\","
            + "\"limit\":" + (parsedQuery.limit() == null ? "null" : parsedQuery.limit()) + ","
            + "\"metric\":\"" + escapeJson(defaultIfBlank(parsedQuery.metric(), "unknown")) + "\","
            + "\"fields\":\"" + escapeJson(String.join(",", parsedQuery.fields())) + "\","
            + "\"aggregate\":" + parsedQuery.aggregate()
            + "}";
    }

    private static String extractJsonStringField(String body, String fieldName) {
        int keyIndex = body.indexOf("\"" + fieldName + "\"");
        if (keyIndex < 0) {
            return null;
        }

        int colonIndex = body.indexOf(':', keyIndex);
        if (colonIndex < 0) {
            return null;
        }

        int start = colonIndex + 1;
        while (start < body.length() && Character.isWhitespace(body.charAt(start))) {
            start++;
        }

        if (start >= body.length() || body.charAt(start) != '"') {
            return null;
        }

        start++;

        StringBuilder sb = new StringBuilder();
        boolean escaping = false;
        for (int i = start; i < body.length(); i++) {
            char current = body.charAt(i);

            if (escaping) {
                switch (current) {
                    case 'n' -> sb.append('\n');
                    case 'r' -> sb.append('\r');
                    case 't' -> sb.append('\t');
                    case '"' -> sb.append('"');
                    case '\\' -> sb.append('\\');
                    default -> sb.append(current);
                }
                escaping = false;
                continue;
            }

            if (current == '\\') {
                escaping = true;
                continue;
            }

            if (current == '"') {
                break;
            }

            sb.append(current);
        }

        String text = sb.toString().trim();
        return text.isBlank() ? null : text;
    }

    private static String extractJsonNullableStringField(String body, String fieldName) {
        int keyIndex = body.indexOf("\"" + fieldName + "\"");
        if (keyIndex < 0) {
            return null;
        }

        int colonIndex = body.indexOf(':', keyIndex);
        if (colonIndex < 0) {
            return null;
        }

        int start = colonIndex + 1;
        while (start < body.length() && Character.isWhitespace(body.charAt(start))) {
            start++;
        }

        if (start + 3 < body.length() && body.substring(start, Math.min(body.length(), start + 4)).equals("null")) {
            return null;
        }

        return extractJsonStringField(body, fieldName);
    }

    private static boolean extractJsonBooleanField(String body, String fieldName) {
        int keyIndex = body.indexOf("\"" + fieldName + "\"");
        if (keyIndex < 0) {
            return false;
        }

        int colonIndex = body.indexOf(':', keyIndex);
        if (colonIndex < 0) {
            return false;
        }

        int start = colonIndex + 1;
        while (start < body.length() && Character.isWhitespace(body.charAt(start))) {
            start++;
        }

        return body.startsWith("true", start);
    }

    private static Integer extractJsonIntegerField(String body, String fieldName) {
        int keyIndex = body.indexOf("\"" + fieldName + "\"");
        if (keyIndex < 0) {
            return null;
        }

        int colonIndex = body.indexOf(':', keyIndex);
        if (colonIndex < 0) {
            return null;
        }

        int start = colonIndex + 1;
        while (start < body.length() && Character.isWhitespace(body.charAt(start))) {
            start++;
        }

        if (start + 3 < body.length() && body.substring(start, Math.min(body.length(), start + 4)).equals("null")) {
            return null;
        }

        int end = start;
        while (end < body.length() && Character.isDigit(body.charAt(end))) {
            end++;
        }
        if (end == start) {
            return null;
        }

        try {
            return Integer.parseInt(body.substring(start, end));
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static List<String> extractJsonStringArrayField(String body, String fieldName) {
        int keyIndex = body.indexOf("\"" + fieldName + "\"");
        if (keyIndex < 0) {
            return List.of();
        }

        int colonIndex = body.indexOf(':', keyIndex);
        if (colonIndex < 0) {
            return List.of();
        }

        int start = body.indexOf('[', colonIndex);
        int end = body.indexOf(']', start);
        if (start < 0 || end < 0 || end <= start) {
            return List.of();
        }

        String rawArray = body.substring(start + 1, end).trim();
        if (rawArray.isBlank()) {
            return List.of();
        }

        return java.util.Arrays.stream(rawArray.split(","))
            .map(String::trim)
            .map(value -> value.replaceAll("^\"|\"$", ""))
            .map(String::trim)
            .filter(value -> !value.isBlank())
            .toList();
    }

    private static String defaultIfBlank(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    private String summarizeResponseBody(String body) {
        if (body == null) {
            return null;
        }

        String compact = body
            .replace("\r", " ")
            .replace("\n", " ")
            .replace("\t", " ")
            .trim();

        if (compact.isBlank()) {
            return null;
        }

        return compact.length() > 300 ? compact.substring(0, 300) + "..." : compact;
    }

    private String escapeJson(String value) {
        return value
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\r", "\\r")
            .replace("\n", "\\n");
    }

    private String safeText(String value) {
        return value == null || value.isBlank() ? "unknown" : value;
    }

    private Product resolveOrderItemProduct(OrderItem item) {
        if (item == null || item.getProductId() == null) {
            return null;
        }
        return productRepository.findById(item.getProductId()).orElse(null);
    }

    private String resolveOrderItemProductName(OrderItem item) {
        Product product = resolveOrderItemProduct(item);
        if (product != null && product.getName() != null && !product.getName().isBlank()) {
            return product.getName();
        }
        if (item != null && item.getProductId() != null) {
            return "Product #" + item.getProductId();
        }
        return "unknown product";
    }

    private String resolveOrderItemSku(OrderItem item) {
        Product product = resolveOrderItemProduct(item);
        if (product != null && product.getSku() != null && !product.getSku().isBlank()) {
            return product.getSku();
        }
        return "unknown";
    }

    private Long extractSingleStoreId(Order order) {
        if (order.getItems() == null || order.getItems().isEmpty()) {
            return null;
        }

        return order.getItems().stream()
            .map(OrderItem::getStoreId)
            .filter(Objects::nonNull)
            .findFirst()
            .orElse(null);
    }

    private double sumStoreOrderTotal(Order order, Long storeId) {
        if (order.getItems() == null) {
            return 0d;
        }

        return order.getItems().stream()
            .filter(item -> storeId == null || Objects.equals(item.getStoreId(), storeId))
            .map(OrderItem::getLineTotal)
            .filter(Objects::nonNull)
            .mapToDouble(Double::doubleValue)
            .sum();
    }

    private String resolveCorporateProductStatus(CorporateCatalogProductResponse product) {
        if (Boolean.FALSE.equals(product.isActive())) {
            return "Inactive";
        }

        int stock = product.stockQuantity() == null ? 0 : product.stockQuantity();
        int lowStockThreshold = product.lowStockThreshold() == null ? 0 : product.lowStockThreshold();
        if (stock <= Math.max(1, lowStockThreshold)) {
            return "Low Stock";
        }

        return "Active";
    }

    private String resolveCustomerKey(Order order) {
        if (order.getUserId() != null) {
            return "USER_ID:" + order.getUserId();
        }
        return "ORDER:" + safeText(order.getOrderNumber());
    }

    private String resolveCustomerDisplayName(Order order) {
        if (order.getUserId() != null) {
            return userRepository.findById(order.getUserId())
                .map(user -> {
                    String firstName = user.getFirstName() == null ? "" : user.getFirstName().trim();
                    String lastName = user.getLastName() == null ? "" : user.getLastName().trim();
                    String fullName = (firstName + " " + lastName).trim();
                    if (!fullName.isBlank()) {
                        return fullName;
                    }
                    return "Customer #" + user.getUserId();
                })
                .filter(Objects::nonNull)
                .orElseGet(() -> "User #" + order.getUserId());
        }

        return safeText(order.getOrderNumber());
    }

    private String resolveReviewerKey(Review review) {
        if (review.getUserId() != null) {
            return "USER_ID:" + review.getUserId();
        }
        return "REVIEW:" + review.getId();
    }

    private String resolveReviewerDisplayName(Review review, Map<Long, User> usersById) {
        if (review.getUserId() != null) {
            User user = usersById.get(review.getUserId());
            if (user != null) {
                String firstName = user.getFirstName() == null ? "" : user.getFirstName().trim();
                String lastName = user.getLastName() == null ? "" : user.getLastName().trim();
                String fullName = (firstName + " " + lastName).trim();
                if (!fullName.isBlank()) {
                    return fullName;
                }
                return "Customer #" + user.getUserId();
            }
        }
        return "Anonymous Customer";
    }

    private boolean isPositiveReview(Review review) {
        if (review.getSentiment() != null) {
            return review.getSentiment() == ReviewSentiment.POSITIVE;
        }
        return review.getStarRating() != null && review.getStarRating() >= 4;
    }


    private String formatDateTime(LocalDateTime value) {
        if (value == null) {
            return "unknown";
        }
        return value.toString();
    }

    private boolean containsAny(String value, String... candidates) {
        for (String candidate : candidates) {
            if (value.contains(candidate)) {
                return true;
            }
        }
        return false;
    }

    private String normalizeSearchText(String value) {
        if (value == null) {
            return "";
        }

        String transliterated = value
            .replace('ı', 'i')
            .replace('İ', 'I')
            .replace('ğ', 'g')
            .replace('Ğ', 'G')
            .replace('ş', 's')
            .replace('Ş', 'S')
            .replace('ç', 'c')
            .replace('Ç', 'C')
            .replace('ö', 'o')
            .replace('Ö', 'O')
            .replace('ü', 'u')
            .replace('Ü', 'U');

        return java.text.Normalizer.normalize(transliterated, java.text.Normalizer.Form.NFD)
            .replaceAll("\\p{M}+", "")
            .toLowerCase(Locale.ROOT)
            .replaceAll("[^a-z0-9 ]+", " ")
            .replaceAll("\\s+", " ")
            .trim();
    }

    private String summarizeStoreItems(Order order, Long storeId) {
        if (order.getItems() == null) {
            return "none";
        }

        List<String> itemNames = order.getItems().stream()
            .filter(item -> storeId == null || Objects.equals(item.getStoreId(), storeId))
            .map(item -> resolveOrderItemProductName(item) + " x" + (item.getQuantity() == null ? 0 : item.getQuantity()))
            .toList();

        return itemNames.isEmpty() ? "none" : String.join(", ", itemNames);
    }

    private record AiContextBundle(
        String catalogContext,
        String authorizedContext,
        List<AiProductCardResponse> productCards
    ) {
    }

    private record SoldItemAggregate(
        String sku,
        String productName,
        int quantitySold,
        double revenue
    ) {
    }

    private record CustomerLoyaltyAggregate(
        String customerKey,
        String displayName,
        int orderCount,
        double totalSpend
    ) {
    }


    private record PositiveReviewAggregate(
        String customerKey,
        String displayName,
        int positiveReviewCount
    ) {
    }

    private record RelativeDuration(
        long amount,
        RelativeTimeUnit unit
    ) {
    }

    private enum RelativeTimeUnit {
        DAY,
        WEEK,
        MONTH,
        YEAR;

        private static RelativeTimeUnit fromToken(String token) {
            if (token == null || token.isBlank()) {
                return null;
            }

            return switch (token) {
                case "gun", "day" -> DAY;
                case "hafta", "week" -> WEEK;
                case "ay", "month" -> MONTH;
                case "yil", "year" -> YEAR;
                default -> null;
            };
        }

    }

    private record ParsedAiQuery(
        String intent,
        String entityType,
        String customerName,
        String resource,
        String operation,
        String timeScope,
        Integer limit,
        String metric,
        List<String> fields,
        boolean aggregate
    ) {
        private static ParsedAiQuery empty() {
            return new ParsedAiQuery("unknown", "unknown", null, "unknown", "unknown", "unknown", null, "unknown", List.of(), false);
        }

        private static ParsedAiQuery fromJson(String body) {
            if (body == null || body.isBlank()) {
                return empty();
            }

            List<String> parsedFields = extractJsonStringArrayField(body, "fields");

            return new ParsedAiQuery(
                defaultIfBlank(extractJsonStringField(body, "intent"), "unknown"),
                defaultIfBlank(extractJsonStringField(body, "entity_type"), "unknown"),
                extractJsonNullableStringField(body, "customer_name"),
                defaultIfBlank(extractJsonStringField(body, "resource"), "unknown"),
                defaultIfBlank(extractJsonStringField(body, "operation"), "unknown"),
                defaultIfBlank(extractJsonStringField(body, "time_scope"), "unknown"),
                extractJsonIntegerField(body, "limit"),
                defaultIfBlank(extractJsonStringField(body, "metric"), "unknown"),
                parsedFields,
                extractJsonBooleanField(body, "aggregate")
            );
        }
    }
}



