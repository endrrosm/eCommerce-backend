package com.ecommerce.backend.service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import com.ecommerce.backend.DTO.request.AiSqlExecutionRequest;
import com.ecommerce.backend.DTO.response.AiSqlExecutionResponse;
import com.fasterxml.jackson.databind.ObjectMapper;

@Service
public class AiSqlExecutionService {
    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public AiSqlExecutionService(NamedParameterJdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public AiSqlExecutionResponse execute(AiSqlExecutionRequest request) {
        try {
            StructuredQuery structuredQuery = objectMapper.readValue(
                defaultJson(request.getStructuredQuery()),
                StructuredQuery.class
            );
            ExecutionContext context = objectMapper.readValue(
                defaultJson(request.getExecutionContext()),
                ExecutionContext.class
            );

            QuerySpec querySpec = buildQuerySpec(structuredQuery, context);
            if (querySpec == null) {
                return new AiSqlExecutionResponse(false, null, null, 0, "unsupported_sql_intent");
            }

            List<Map<String, Object>> rows = jdbcTemplate.queryForList(querySpec.sql(), querySpec.params());
            String queryResult = objectMapper.writeValueAsString(rows);
            return new AiSqlExecutionResponse(true, querySpec.sql(), queryResult, rows.size(), null);
        } catch (Exception ex) {
            return new AiSqlExecutionResponse(false, null, null, 0, ex.getMessage());
        }
    }

    private QuerySpec buildQuerySpec(StructuredQuery query, ExecutionContext context) {
        if (query == null || context == null) {
            return null;
        }
        return buildQuerySpecFromPlan(query.text2SqlPlan(), context);
    }

    private QuerySpec buildQuerySpecFromPlan(Text2SqlPlan plan, ExecutionContext context) {
        if (plan == null) {
            return null;
        }

        return switch (safe(plan.resource())) {
            case "product" -> productPlan(plan, context);
            case "review" -> reviewPlan(plan, context);
            case "customer" -> customerPlan(plan, context);
            case "order" -> orderPlan(plan, context);
            case "store" -> storePlan(plan, context);
            case "analytics" -> analyticsPlan(plan, context);
            default -> null;
        };
    }

    private QuerySpec topSpendingCustomers(StructuredQuery query, ExecutionContext context) {
        MapSqlParameterSource params = baseParams(query, context);
        params.addValue("limit", limit(query.limit(), 5));
        return new QuerySpec("""
            SELECT o.user_id,
                   COALESCE(NULLIF(TRIM(CONCAT(COALESCE(u.first_name, ''), ' ', COALESCE(u.last_name, ''))), ''), CONCAT('Customer #', o.user_id)) AS customer_name,
                   COUNT(DISTINCT o.id) AS order_count,
                   COALESCE(SUM(oi.line_total), 0) AS total_spend
            FROM orders o
            JOIN order_items oi ON oi.order_id = o.id
            LEFT JOIN users u ON u.id = o.user_id
            WHERE oi.store_id = :storeId
              AND (:startAt IS NULL OR o.created_at >= :startAt)
              AND (:endAt IS NULL OR o.created_at < :endAt)
            GROUP BY o.user_id, customer_name
            ORDER BY total_spend DESC, order_count DESC
            LIMIT :limit
            """, params);
    }

    private QuerySpec mostLoyalCustomers(StructuredQuery query, ExecutionContext context) {
        MapSqlParameterSource params = baseParams(query, context);
        params.addValue("limit", limit(query.limit(), 5));
        return new QuerySpec("""
            SELECT o.user_id,
                   COALESCE(NULLIF(TRIM(CONCAT(COALESCE(u.first_name, ''), ' ', COALESCE(u.last_name, ''))), ''), CONCAT('Customer #', o.user_id)) AS customer_name,
                   COUNT(DISTINCT o.id) AS order_count,
                   COALESCE(SUM(oi.line_total), 0) AS total_spend
            FROM orders o
            JOIN order_items oi ON oi.order_id = o.id
            LEFT JOIN users u ON u.id = o.user_id
            WHERE oi.store_id = :storeId
              AND (:startAt IS NULL OR o.created_at >= :startAt)
              AND (:endAt IS NULL OR o.created_at < :endAt)
            GROUP BY o.user_id, customer_name
            ORDER BY order_count DESC, total_spend DESC
            LIMIT :limit
            """, params);
    }

    private QuerySpec productPlan(Text2SqlPlan plan, ExecutionContext context) {
        String selectorType = plan.selectorType();
        String requestedField = safe(plan.requestedField());
        String purchaseScope = findFilterValue(plan, "purchase_scope");

        if (!isCorporateScope(context) && "current_user".equalsIgnoreCase(safe(purchaseScope))) {
            QuerySpec purchasedScoped = purchasedScopedProductSelectorPlan(plan, context, selectorType, requestedField);
            if (purchasedScoped != null) {
                return purchasedScoped;
            }
        }

        if ("top_selling".equalsIgnoreCase(selectorType)) {
            return topSellingProductPlan(plan, context, requestedField);
        }
        if ("lowest_selling".equalsIgnoreCase(selectorType)) {
            return lowestSellingProductPlan(plan, context, requestedField);
        }
        if ("top_reviewed".equalsIgnoreCase(selectorType)) {
            return reviewedProductPlan(plan, context, true);
        }
        if ("top_rated".equalsIgnoreCase(selectorType)) {
            return ratedProductPlan(plan, context, true);
        }
        if ("low_rated".equalsIgnoreCase(selectorType)) {
            return ratedProductPlan(plan, context, false);
        }
        if ("highest_price".equalsIgnoreCase(selectorType)) {
            return pricedProductPlan(plan, context, true);
        }
        if ("lowest_price".equalsIgnoreCase(selectorType)) {
            return pricedProductPlan(plan, context, false);
        }
        if ("highest_stock".equalsIgnoreCase(selectorType)) {
            return stockSortedProductPlan(plan, context, true);
        }
        if ("lowest_stock".equalsIgnoreCase(selectorType)) {
            return stockSortedProductPlan(plan, context, false);
        }
        if ("latest".equalsIgnoreCase(selectorType)) {
            return latestProductPlan(plan, context, requestedField);
        }
        if ("explicit_product".equalsIgnoreCase(selectorType)) {
            return explicitProductPlan(plan, context);
        }
        if ("all".equalsIgnoreCase(selectorType)
            && ("list".equalsIgnoreCase(requestedField) || "summary".equalsIgnoreCase(requestedField))) {
            return filteredProductListPlan(plan, context);
        }
        return null;
    }

    private QuerySpec topSellingProductPlan(Text2SqlPlan plan, ExecutionContext context, String requestedField) {
        return sellingSortedProductPlan(plan, context, requestedField, true);
    }

    private QuerySpec lowestSellingProductPlan(Text2SqlPlan plan, ExecutionContext context, String requestedField) {
        return sellingSortedProductPlan(plan, context, requestedField, false);
    }

    private QuerySpec sellingSortedProductPlan(Text2SqlPlan plan, ExecutionContext context, String requestedField, boolean descending) {
        MapSqlParameterSource params = basePlanParams(plan, context);
        StringBuilder whereClause = new StringBuilder(orderScopePredicate(context, "o", "oi"));
        appendNumericProductFilterClause(whereClause, params, plan, "stock_quantity", "p.stock_quantity");
        appendNumericProductFilterClause(whereClause, params, plan, "price", "p.price");
        appendNumericProductFilterClause(whereClause, params, plan, "review_count", "p.review_count");
        String sortDirection = descending ? "DESC" : "ASC";
        appendCategoryOrProductFamilyFilterClause(whereClause, params, plan, "c.name", "p.name");
        appendTextProductFilterClause(whereClause, params, plan, "brand_name", "p.brand");
        if ("rating".equalsIgnoreCase(requestedField)) {
            return new QuerySpec("""
                WITH selected_product AS (
                    SELECT p.id, p.name, p.average_rating, p.review_count, p.price, p.stock_quantity,
                           SUM(oi.quantity) AS quantity_sold,
                           SUM(oi.line_total) AS revenue
                    FROM order_items oi
                    JOIN orders o ON o.id = oi.order_id
                    JOIN products p ON p.id = oi.product_id
                    LEFT JOIN categories c ON c.id = p.category_id
                    WHERE %s
                      AND (:startAt IS NULL OR o.created_at >= :startAt)
                      AND (:endAt IS NULL OR o.created_at < :endAt)
                    GROUP BY p.id, p.name, p.average_rating, p.review_count, p.price, p.stock_quantity
                    ORDER BY quantity_sold %s, revenue %s
                    LIMIT 1
                )
                SELECT name,
                       average_rating AS rating,
                       review_count,
                       quantity_sold,
                       revenue
                FROM selected_product
                """.formatted(whereClause, sortDirection, sortDirection), params);
        }
        if ("price".equalsIgnoreCase(requestedField)) {
            return new QuerySpec("""
                WITH selected_product AS (
                    SELECT p.id, p.name, p.price, p.currency, p.average_rating, p.review_count,
                           SUM(oi.quantity) AS quantity_sold,
                           SUM(oi.line_total) AS revenue
                    FROM order_items oi
                    JOIN orders o ON o.id = oi.order_id
                    JOIN products p ON p.id = oi.product_id
                    LEFT JOIN categories c ON c.id = p.category_id
                    WHERE %s
                      AND (:startAt IS NULL OR o.created_at >= :startAt)
                      AND (:endAt IS NULL OR o.created_at < :endAt)
                    GROUP BY p.id, p.name, p.price, p.currency, p.average_rating, p.review_count
                    ORDER BY quantity_sold %s, revenue %s
                    LIMIT 1
                )
                SELECT name, price, currency, average_rating, review_count, quantity_sold, revenue
                FROM selected_product
                """.formatted(whereClause, sortDirection, sortDirection), params);
        }
        if ("stock".equalsIgnoreCase(requestedField)) {
            return new QuerySpec("""
                WITH selected_product AS (
                    SELECT p.id, p.name, p.stock_quantity, p.average_rating, p.review_count,
                           SUM(oi.quantity) AS quantity_sold,
                           SUM(oi.line_total) AS revenue
                    FROM order_items oi
                    JOIN orders o ON o.id = oi.order_id
                    JOIN products p ON p.id = oi.product_id
                    LEFT JOIN categories c ON c.id = p.category_id
                    WHERE %s
                      AND (:startAt IS NULL OR o.created_at >= :startAt)
                      AND (:endAt IS NULL OR o.created_at < :endAt)
                    GROUP BY p.id, p.name, p.stock_quantity, p.average_rating, p.review_count
                    ORDER BY quantity_sold %s, revenue %s
                    LIMIT 1
                )
                SELECT name, stock_quantity, average_rating, review_count, quantity_sold, revenue
                FROM selected_product
                """.formatted(whereClause, sortDirection, sortDirection), params);
        }
        if ("review_count".equalsIgnoreCase(requestedField)) {
            return new QuerySpec("""
                WITH selected_product AS (
                    SELECT p.id, p.name, p.review_count, p.average_rating,
                           SUM(oi.quantity) AS quantity_sold,
                           SUM(oi.line_total) AS revenue
                    FROM order_items oi
                    JOIN orders o ON o.id = oi.order_id
                    JOIN products p ON p.id = oi.product_id
                    LEFT JOIN categories c ON c.id = p.category_id
                    WHERE %s
                      AND (:startAt IS NULL OR o.created_at >= :startAt)
                      AND (:endAt IS NULL OR o.created_at < :endAt)
                    GROUP BY p.id, p.name, p.review_count, p.average_rating
                    ORDER BY quantity_sold %s, revenue %s
                    LIMIT 1
                )
                SELECT name, review_count, average_rating AS rating, quantity_sold, revenue
                FROM selected_product
                """.formatted(whereClause, sortDirection, sortDirection), params);
        }
        return new QuerySpec("""
            SELECT p.id, p.name, p.sku, p.average_rating, p.review_count, p.price, p.currency, p.stock_quantity,
                   SUM(oi.quantity) AS quantity_sold,
                   SUM(oi.line_total) AS revenue
            FROM order_items oi
            JOIN orders o ON o.id = oi.order_id
            JOIN products p ON p.id = oi.product_id
            LEFT JOIN categories c ON c.id = p.category_id
            WHERE %s
              AND (:startAt IS NULL OR o.created_at >= :startAt)
              AND (:endAt IS NULL OR o.created_at < :endAt)
            GROUP BY p.id, p.name, p.sku, p.average_rating, p.review_count, p.price, p.currency, p.stock_quantity
            ORDER BY quantity_sold %s, revenue %s
            LIMIT :limit
            """.formatted(whereClause, sortDirection, sortDirection), params);
    }

    private QuerySpec ratedProductPlan(Text2SqlPlan plan, ExecutionContext context, boolean descending) {
        MapSqlParameterSource params = new MapSqlParameterSource()
            .addValue("storeId", context.storeId())
            .addValue("limit", limit(plan.limit(), 5));
        StringBuilder whereClause = new StringBuilder(productScopePredicate(context, "products"));
        appendNumericProductFilterClause(whereClause, params, plan, "stock_quantity", "products.stock_quantity");
        appendNumericProductFilterClause(whereClause, params, plan, "price", "products.price");
        appendNumericProductFilterClause(whereClause, params, plan, "review_count", "products.review_count");
        appendCategoryOrProductFamilyFilterClause(whereClause, params, plan, "c.name", "products.name");
        appendTextProductFilterClause(whereClause, params, plan, "brand_name", "products.brand");
        return new QuerySpec("""
            SELECT products.id, products.sku, products.name, products.stock_quantity, products.price, products.currency, products.average_rating, products.review_count
            FROM products
            LEFT JOIN categories c ON c.id = products.category_id
            WHERE %s
              AND products.review_count > 0
            ORDER BY products.average_rating %s, products.review_count DESC, products.name ASC
            LIMIT :limit
            """.formatted(whereClause, descending ? "DESC" : "ASC"), params);
    }

    private QuerySpec reviewedProductPlan(Text2SqlPlan plan, ExecutionContext context, boolean descending) {
        MapSqlParameterSource params = new MapSqlParameterSource()
            .addValue("storeId", context.storeId())
            .addValue("limit", limit(plan.limit(), 5));
        StringBuilder whereClause = new StringBuilder(productScopePredicate(context, "products"));
        appendNumericProductFilterClause(whereClause, params, plan, "stock_quantity", "products.stock_quantity");
        appendNumericProductFilterClause(whereClause, params, plan, "price", "products.price");
        appendNumericProductFilterClause(whereClause, params, plan, "review_count", "products.review_count");
        appendCategoryOrProductFamilyFilterClause(whereClause, params, plan, "c.name", "products.name");
        appendTextProductFilterClause(whereClause, params, plan, "brand_name", "products.brand");
        return new QuerySpec("""
            SELECT products.id, products.sku, products.name, products.stock_quantity, products.price, products.currency, products.average_rating, products.review_count
            FROM products
            LEFT JOIN categories c ON c.id = products.category_id
            WHERE %s
              AND products.review_count > 0
            ORDER BY products.review_count %s, products.average_rating DESC, products.name ASC
            LIMIT :limit
            """.formatted(whereClause, descending ? "DESC" : "ASC"), params);
    }

    private QuerySpec pricedProductPlan(Text2SqlPlan plan, ExecutionContext context, boolean descending) {
        MapSqlParameterSource params = new MapSqlParameterSource()
            .addValue("storeId", context.storeId())
            .addValue("limit", limit(plan.limit(), 5));
        StringBuilder whereClause = new StringBuilder(productScopePredicate(context, "products"));
        appendNumericProductFilterClause(whereClause, params, plan, "stock_quantity", "products.stock_quantity");
        appendNumericProductFilterClause(whereClause, params, plan, "price", "products.price");
        appendNumericProductFilterClause(whereClause, params, plan, "review_count", "products.review_count");
        appendCategoryOrProductFamilyFilterClause(whereClause, params, plan, "c.name", "products.name");
        appendTextProductFilterClause(whereClause, params, plan, "brand_name", "products.brand");
        return new QuerySpec("""
            SELECT products.id, products.sku, products.name, products.stock_quantity, products.price, products.currency, products.average_rating, products.review_count
            FROM products
            LEFT JOIN categories c ON c.id = products.category_id
            WHERE %s
            ORDER BY products.price %s, products.name ASC
            LIMIT :limit
            """.formatted(whereClause, descending ? "DESC" : "ASC"), params);
    }

    private QuerySpec stockSortedProductPlan(Text2SqlPlan plan, ExecutionContext context, boolean descending) {
        MapSqlParameterSource params = new MapSqlParameterSource()
            .addValue("storeId", context.storeId())
            .addValue("limit", limit(plan.limit(), 5));
        StringBuilder whereClause = new StringBuilder(productScopePredicate(context, "products"));
        appendNumericProductFilterClause(whereClause, params, plan, "stock_quantity", "products.stock_quantity");
        appendNumericProductFilterClause(whereClause, params, plan, "price", "products.price");
        appendNumericProductFilterClause(whereClause, params, plan, "review_count", "products.review_count");
        appendCategoryOrProductFamilyFilterClause(whereClause, params, plan, "c.name", "products.name");
        appendTextProductFilterClause(whereClause, params, plan, "brand_name", "products.brand");
        return new QuerySpec("""
            SELECT products.id, products.sku, products.name, products.stock_quantity, products.price, products.currency, products.average_rating, products.review_count
            FROM products
            LEFT JOIN categories c ON c.id = products.category_id
            WHERE %s
            ORDER BY products.stock_quantity %s, products.name ASC
            LIMIT :limit
            """.formatted(whereClause, descending ? "DESC" : "ASC"), params);
    }

    private QuerySpec latestProductPlan(Text2SqlPlan plan, ExecutionContext context, String requestedField) {
        MapSqlParameterSource params = basePlanParams(plan, context);
        params.addValue("limit", limit(plan.limit(), 1));
        StringBuilder whereClause = new StringBuilder(orderScopePredicate(context, "o", "oi"));
        appendNumericProductFilterClause(whereClause, params, plan, "stock_quantity", "p.stock_quantity");
        appendNumericProductFilterClause(whereClause, params, plan, "price", "p.price");
        appendNumericProductFilterClause(whereClause, params, plan, "review_count", "p.review_count");
        appendCategoryOrProductFamilyFilterClause(whereClause, params, plan, "c.name", "p.name");
        appendTextProductFilterClause(whereClause, params, plan, "brand_name", "p.brand");
        return new QuerySpec("""
            SELECT p.id,
                   p.sku,
                   p.name,
                   p.stock_quantity,
                   p.price,
                   p.currency,
                   p.average_rating,
                   p.review_count,
                   o.created_at AS order_created_at,
                   oi.quantity,
                   oi.line_total
            FROM orders o
            JOIN order_items oi ON oi.order_id = o.id
            JOIN products p ON p.id = oi.product_id
            LEFT JOIN categories c ON c.id = p.category_id
            WHERE %s
              AND (:startAt IS NULL OR o.created_at >= :startAt)
              AND (:endAt IS NULL OR o.created_at < :endAt)
            ORDER BY o.created_at DESC, oi.id DESC
            LIMIT :limit
            """.formatted(whereClause), params);
    }

    private QuerySpec filteredProductListPlan(Text2SqlPlan plan, ExecutionContext context) {
        String purchaseScope = findFilterValue(plan, "purchase_scope");
        if (!isCorporateScope(context) && "current_user".equalsIgnoreCase(safe(purchaseScope))) {
            return purchasedProductListPlan(plan, context);
        }
        MapSqlParameterSource params = new MapSqlParameterSource()
            .addValue("storeId", context.storeId())
            .addValue("limit", limit(plan.limit(), 10));
        StringBuilder whereClause = new StringBuilder(productScopePredicate(context, "products"));
        appendNumericProductFilterClause(whereClause, params, plan, "stock_quantity", "products.stock_quantity");
        appendNumericProductFilterClause(whereClause, params, plan, "price", "products.price");
        appendNumericProductFilterClause(whereClause, params, plan, "review_count", "products.review_count");
        appendCategoryOrProductFamilyFilterClause(whereClause, params, plan, "c.name", "products.name");
        appendTextProductFilterClause(whereClause, params, plan, "brand_name", "products.brand");
        return new QuerySpec("""
            SELECT products.id, products.sku, products.name, products.stock_quantity, products.price, products.currency, products.average_rating, products.review_count
            FROM products
            LEFT JOIN categories c ON c.id = products.category_id
            WHERE %s
            ORDER BY products.stock_quantity ASC, products.name ASC
            LIMIT :limit
            """.formatted(whereClause), params);
    }

    private QuerySpec purchasedProductListPlan(Text2SqlPlan plan, ExecutionContext context) {
        MapSqlParameterSource params = basePlanParams(plan, context);
        params.addValue("limit", limit(plan.limit(), 10));
        StringBuilder whereClause = new StringBuilder("o.user_id = :userId");
        appendNumericProductFilterClause(whereClause, params, plan, "stock_quantity", "p.stock_quantity");
        appendNumericProductFilterClause(whereClause, params, plan, "price", "p.price");
        appendNumericProductFilterClause(whereClause, params, plan, "review_count", "p.review_count");
        appendCategoryOrProductFamilyFilterClause(whereClause, params, plan, "c.name", "p.name");
        appendTextProductFilterClause(whereClause, params, plan, "brand_name", "p.brand");
        return new QuerySpec("""
            SELECT p.id,
                   p.sku,
                   p.name,
                   p.stock_quantity,
                   p.price,
                   p.currency,
                   p.average_rating,
                   p.review_count,
                   COALESCE(SUM(oi.quantity), 0) AS quantity_purchased,
                   COALESCE(SUM(oi.line_total), 0) AS total_spend,
                   MAX(o.created_at) AS last_order_at
            FROM orders o
            JOIN order_items oi ON oi.order_id = o.id
            JOIN products p ON p.id = oi.product_id
            LEFT JOIN categories c ON c.id = p.category_id
            WHERE %s
              AND (:startAt IS NULL OR o.created_at >= :startAt)
              AND (:endAt IS NULL OR o.created_at < :endAt)
            GROUP BY p.id, p.sku, p.name, p.stock_quantity, p.price, p.currency, p.average_rating, p.review_count
            ORDER BY last_order_at DESC, quantity_purchased DESC, name ASC
            LIMIT :limit
            """.formatted(whereClause), params);
    }

    private QuerySpec purchasedScopedProductSelectorPlan(Text2SqlPlan plan, ExecutionContext context, String selectorType, String requestedField) {
        if (!"list".equalsIgnoreCase(requestedField) && !"summary".equalsIgnoreCase(requestedField)) {
            return null;
        }
        return switch (safe(selectorType).toLowerCase(Locale.ROOT)) {
            case "all" -> purchasedProductListPlan(plan, context);
            case "highest_price" -> purchasedRankedProductsPlan(plan, context, "p.price DESC, p.name ASC", false);
            case "lowest_price" -> purchasedRankedProductsPlan(plan, context, "p.price ASC, p.name ASC", false);
            case "top_rated" -> purchasedRankedProductsPlan(plan, context, "p.average_rating DESC, p.review_count DESC, p.name ASC", true);
            case "low_rated" -> purchasedRankedProductsPlan(plan, context, "p.average_rating ASC, p.review_count DESC, p.name ASC", true);
            case "top_reviewed" -> purchasedRankedProductsPlan(plan, context, "p.review_count DESC, p.average_rating DESC, p.name ASC", true);
            case "highest_stock" -> purchasedRankedProductsPlan(plan, context, "p.stock_quantity DESC, p.name ASC", false);
            case "lowest_stock" -> purchasedRankedProductsPlan(plan, context, "p.stock_quantity ASC, p.name ASC", false);
            default -> null;
        };
    }

    private QuerySpec purchasedRankedProductsPlan(Text2SqlPlan plan, ExecutionContext context, String orderByClause, boolean requireReviewed) {
        MapSqlParameterSource params = basePlanParams(plan, context);
        params.addValue("limit", limit(plan.limit(), 10));
        StringBuilder whereClause = new StringBuilder("o.user_id = :userId");
        appendNumericProductFilterClause(whereClause, params, plan, "stock_quantity", "p.stock_quantity");
        appendNumericProductFilterClause(whereClause, params, plan, "price", "p.price");
        appendNumericProductFilterClause(whereClause, params, plan, "review_count", "p.review_count");
        appendCategoryOrProductFamilyFilterClause(whereClause, params, plan, "c.name", "p.name");
        appendTextProductFilterClause(whereClause, params, plan, "brand_name", "p.brand");
        if (requireReviewed) {
            whereClause.append("\n  AND p.review_count > 0");
        }
        return new QuerySpec("""
            SELECT p.id,
                   p.sku,
                   p.name,
                   p.stock_quantity,
                   p.price,
                   p.currency,
                   p.average_rating,
                   p.review_count,
                   COALESCE(SUM(oi.quantity), 0) AS quantity_purchased,
                   COALESCE(SUM(oi.line_total), 0) AS total_spend,
                   MAX(o.created_at) AS last_order_at
            FROM orders o
            JOIN order_items oi ON oi.order_id = o.id
            JOIN products p ON p.id = oi.product_id
            LEFT JOIN categories c ON c.id = p.category_id
            WHERE %s
              AND (:startAt IS NULL OR o.created_at >= :startAt)
              AND (:endAt IS NULL OR o.created_at < :endAt)
            GROUP BY p.id, p.sku, p.name, p.stock_quantity, p.price, p.currency, p.average_rating, p.review_count
            ORDER BY %s
            LIMIT :limit
            """.formatted(whereClause, orderByClause), params);
    }

    private QuerySpec explicitProductPlan(Text2SqlPlan plan, ExecutionContext context) {
        String productName = resolveEntityName(plan);
        if (productName == null || productName.isBlank()) {
            return null;
        }
        MapSqlParameterSource params = new MapSqlParameterSource()
            .addValue("storeId", context.storeId());
        StringBuilder whereClause = new StringBuilder(productScopePredicate(context, "products"));
        String productMatch = buildProductMatchClause("products", productName, params);
        appendCategoryOrProductFamilyFilterClause(whereClause, params, plan, "c.name", "products.name");
        appendTextProductFilterClause(whereClause, params, plan, "brand_name", "products.brand");
        whereClause.append("\n  AND ").append(productMatch);
        return new QuerySpec("""
            SELECT products.id, products.sku, products.name, products.stock_quantity, products.price, products.currency, products.average_rating, products.review_count
            FROM products
            LEFT JOIN categories c ON c.id = products.category_id
            WHERE %s
            ORDER BY CHAR_LENGTH(products.name) ASC, products.review_count DESC
            LIMIT 1
            """.formatted(whereClause), params);
    }

    private QuerySpec reviewPlan(Text2SqlPlan plan, ExecutionContext context) {
        String selectorType = plan.selectorType();
        String requestedField = safe(plan.requestedField());
        if ("explicit_product".equalsIgnoreCase(selectorType)) {
            if ("review_count".equalsIgnoreCase(requestedField) || "summary".equalsIgnoreCase(requestedField)) {
                return productReviewCountPlan(plan, context, false);
            }
            return productReviewPlan(plan, context, false);
        }
        if ("top_selling".equalsIgnoreCase(selectorType)) {
            if ("review_count".equalsIgnoreCase(requestedField) || "summary".equalsIgnoreCase(requestedField)) {
                return productReviewCountPlan(plan, context, true);
            }
            return productReviewPlan(plan, context, true);
        }
        if ("all".equalsIgnoreCase(selectorType)) {
            if ("comments".equalsIgnoreCase(requestedField)) {
                return ownReviewCommentsPlan(plan, context);
            }
            if ("list".equalsIgnoreCase(requestedField)) {
                return ownReviewedProductsPlan(plan, context);
            }
            if ("review_count".equalsIgnoreCase(requestedField) || "summary".equalsIgnoreCase(requestedField)) {
                return ownReviewCountPlan(plan, context);
            }
        }
        return null;
    }

    private QuerySpec productReviewPlan(Text2SqlPlan plan, ExecutionContext context, boolean topSellingSelector) {
        MapSqlParameterSource params = basePlanParams(plan, context);
        params.addValue("limit", limit(plan.limit(), 5));
        if (!topSellingSelector) {
            String productName = resolveEntityName(plan);
            if (productName == null || productName.isBlank()) {
                return null;
            }
            String productScope = productScopePredicate(context, "p");
            String productMatch = buildProductMatchClause("p", productName, params);
            return new QuerySpec("""
                SELECT r.id, r.created_at, r.star_rating, r.comment, p.name AS product_name,
                       COALESCE(NULLIF(TRIM(CONCAT(COALESCE(u.first_name, ''), ' ', COALESCE(u.last_name, ''))), ''), CONCAT('Customer #', r.user_id)) AS customer_name
                FROM reviews r
                JOIN products p ON p.id = r.product_id
                LEFT JOIN users u ON u.id = r.user_id
                WHERE %s
                  AND %s
                  AND (:startAt IS NULL OR r.created_at >= :startAt)
                  AND (:endAt IS NULL OR r.created_at < :endAt)
                ORDER BY r.created_at DESC
                LIMIT :limit
                """.formatted(productScope, productMatch), params);
        }
        String orderScope = orderScopePredicate(context, "o", "oi");
        return new QuerySpec("""
            WITH top_product AS (
                SELECT p.id, p.name
                FROM order_items oi
                JOIN orders o ON o.id = oi.order_id
                JOIN products p ON p.id = oi.product_id
                WHERE %s
                  AND (:startAt IS NULL OR o.created_at >= :startAt)
                  AND (:endAt IS NULL OR o.created_at < :endAt)
                GROUP BY p.id, p.name
                ORDER BY SUM(oi.quantity) DESC, SUM(oi.line_total) DESC
                LIMIT 1
            )
            SELECT r.id, r.created_at, r.star_rating, r.comment, tp.name AS product_name,
                   COALESCE(NULLIF(TRIM(CONCAT(COALESCE(u.first_name, ''), ' ', COALESCE(u.last_name, ''))), ''), CONCAT('Customer #', r.user_id)) AS customer_name
            FROM reviews r
            JOIN top_product tp ON tp.id = r.product_id
            LEFT JOIN users u ON u.id = r.user_id
            WHERE (:startAt IS NULL OR r.created_at >= :startAt)
              AND (:endAt IS NULL OR r.created_at < :endAt)
            ORDER BY r.created_at DESC
            LIMIT :limit
            """.formatted(orderScope), params);
    }

    private QuerySpec ownReviewCommentsPlan(Text2SqlPlan plan, ExecutionContext context) {
        MapSqlParameterSource params = basePlanParams(plan, context);
        params.addValue("limit", limit(plan.limit(), 5));
        if (isCorporateScope(context)) {
            return new QuerySpec("""
                SELECT r.id,
                       r.created_at,
                       r.star_rating,
                       r.comment,
                       p.name AS product_name,
                       COALESCE(NULLIF(TRIM(CONCAT(COALESCE(u.first_name, ''), ' ', COALESCE(u.last_name, ''))), ''), CONCAT('Customer #', r.user_id)) AS customer_name
                FROM reviews r
                JOIN products p ON p.id = r.product_id
                LEFT JOIN users u ON u.id = r.user_id
                WHERE p.store_id = :storeId
                  AND (:startAt IS NULL OR r.created_at >= :startAt)
                  AND (:endAt IS NULL OR r.created_at < :endAt)
                ORDER BY r.created_at DESC
                LIMIT :limit
                """, params);
        }
        return new QuerySpec("""
            SELECT r.id,
                   r.created_at,
                   r.star_rating,
                   r.comment,
                   p.name AS product_name,
                   COALESCE(NULLIF(TRIM(CONCAT(COALESCE(u.first_name, ''), ' ', COALESCE(u.last_name, ''))), ''), CONCAT('Customer #', r.user_id)) AS customer_name
            FROM reviews r
            JOIN products p ON p.id = r.product_id
            LEFT JOIN users u ON u.id = r.user_id
            WHERE r.user_id = :userId
              AND (:startAt IS NULL OR r.created_at >= :startAt)
              AND (:endAt IS NULL OR r.created_at < :endAt)
            ORDER BY r.created_at DESC
            LIMIT :limit
            """, params);
    }

    private QuerySpec ownReviewedProductsPlan(Text2SqlPlan plan, ExecutionContext context) {
        MapSqlParameterSource params = basePlanParams(plan, context);
        params.addValue("limit", limit(plan.limit(), 10));
        if (isCorporateScope(context)) {
            return new QuerySpec("""
                SELECT p.id,
                       p.name AS product_name,
                       COUNT(*) AS review_count,
                       MAX(r.created_at) AS latest_review_at,
                       AVG(r.star_rating) AS average_rating
                FROM reviews r
                JOIN products p ON p.id = r.product_id
                WHERE p.store_id = :storeId
                  AND (:startAt IS NULL OR r.created_at >= :startAt)
                  AND (:endAt IS NULL OR r.created_at < :endAt)
                GROUP BY p.id, p.name
                ORDER BY latest_review_at DESC, review_count DESC, product_name ASC
                LIMIT :limit
                """, params);
        }
        return new QuerySpec("""
            SELECT p.id,
                   p.name AS product_name,
                   COUNT(*) AS review_count,
                   MAX(r.created_at) AS latest_review_at,
                   AVG(r.star_rating) AS average_rating
            FROM reviews r
            JOIN products p ON p.id = r.product_id
            WHERE r.user_id = :userId
              AND (:startAt IS NULL OR r.created_at >= :startAt)
              AND (:endAt IS NULL OR r.created_at < :endAt)
            GROUP BY p.id, p.name
            ORDER BY latest_review_at DESC, review_count DESC, product_name ASC
            LIMIT :limit
            """, params);
    }

    private QuerySpec ownReviewCountPlan(Text2SqlPlan plan, ExecutionContext context) {
        MapSqlParameterSource params = basePlanParams(plan, context);
        if (isCorporateScope(context)) {
            return new QuerySpec("""
                SELECT COUNT(*) AS review_count,
                       COUNT(DISTINCT r.user_id) AS reviewer_count
                FROM reviews r
                JOIN products p ON p.id = r.product_id
                WHERE p.store_id = :storeId
                  AND (:startAt IS NULL OR r.created_at >= :startAt)
                  AND (:endAt IS NULL OR r.created_at < :endAt)
                """, params);
        }
        return new QuerySpec("""
            SELECT COUNT(*) AS review_count
            FROM reviews r
            WHERE r.user_id = :userId
              AND (:startAt IS NULL OR r.created_at >= :startAt)
              AND (:endAt IS NULL OR r.created_at < :endAt)
            """, params);
    }

    private QuerySpec productReviewCountPlan(Text2SqlPlan plan, ExecutionContext context, boolean topSellingSelector) {
        MapSqlParameterSource params = basePlanParams(plan, context);
        if (!topSellingSelector) {
            String productName = resolveEntityName(plan);
            if (productName == null || productName.isBlank()) {
                return null;
            }
            String productScope = productScopePredicate(context, "p");
            String productMatch = buildProductMatchClause("p", productName, params);
            if (isCorporateScope(context)) {
                return new QuerySpec("""
                    SELECT p.name AS product_name,
                           COUNT(*) AS review_count,
                           AVG(r.star_rating) AS average_rating
                    FROM reviews r
                    JOIN products p ON p.id = r.product_id
                    WHERE %s
                      AND %s
                      AND (:startAt IS NULL OR r.created_at >= :startAt)
                      AND (:endAt IS NULL OR r.created_at < :endAt)
                    GROUP BY p.id, p.name
                    ORDER BY review_count DESC, product_name ASC
                    LIMIT 1
                    """.formatted(productScope, productMatch), params);
            }
            return new QuerySpec("""
                SELECT p.name AS product_name,
                       COUNT(*) AS review_count,
                       AVG(r.star_rating) AS average_rating,
                       MAX(r.created_at) AS latest_review_at
                FROM reviews r
                JOIN products p ON p.id = r.product_id
                WHERE r.user_id = :userId
                  AND %s
                  AND (:startAt IS NULL OR r.created_at >= :startAt)
                  AND (:endAt IS NULL OR r.created_at < :endAt)
                GROUP BY p.id, p.name
                ORDER BY review_count DESC, latest_review_at DESC, product_name ASC
                LIMIT 1
                """.formatted(productMatch), params);
        }
        String orderScope = orderScopePredicate(context, "o", "oi");
        if (isCorporateScope(context)) {
            return new QuerySpec("""
                WITH top_product AS (
                    SELECT p.id, p.name
                    FROM order_items oi
                    JOIN orders o ON o.id = oi.order_id
                    JOIN products p ON p.id = oi.product_id
                    WHERE %s
                      AND (:startAt IS NULL OR o.created_at >= :startAt)
                      AND (:endAt IS NULL OR o.created_at < :endAt)
                    GROUP BY p.id, p.name
                    ORDER BY SUM(oi.quantity) DESC, SUM(oi.line_total) DESC
                    LIMIT 1
                )
                SELECT tp.name AS product_name,
                       COUNT(*) AS review_count,
                       AVG(r.star_rating) AS average_rating
                FROM reviews r
                JOIN top_product tp ON tp.id = r.product_id
                WHERE (:startAt IS NULL OR r.created_at >= :startAt)
                  AND (:endAt IS NULL OR r.created_at < :endAt)
                GROUP BY tp.name
                """.formatted(orderScope), params);
        }
        return new QuerySpec("""
            WITH top_product AS (
                SELECT p.id, p.name
                FROM order_items oi
                JOIN orders o ON o.id = oi.order_id
                JOIN products p ON p.id = oi.product_id
                WHERE %s
                  AND (:startAt IS NULL OR o.created_at >= :startAt)
                  AND (:endAt IS NULL OR o.created_at < :endAt)
                GROUP BY p.id, p.name
                ORDER BY SUM(oi.quantity) DESC, SUM(oi.line_total) DESC
                LIMIT 1
            )
            SELECT tp.name AS product_name,
                   COUNT(*) AS review_count,
                   AVG(r.star_rating) AS average_rating,
                   MAX(r.created_at) AS latest_review_at
            FROM reviews r
            JOIN top_product tp ON tp.id = r.product_id
            WHERE r.user_id = :userId
              AND (:startAt IS NULL OR r.created_at >= :startAt)
              AND (:endAt IS NULL OR r.created_at < :endAt)
            GROUP BY tp.name
            """.formatted(orderScope), params);
    }

    private QuerySpec customerPlan(Text2SqlPlan plan, ExecutionContext context) {
        String selectorType = plan.selectorType();
        if ("explicit_product".equalsIgnoreCase(selectorType)) {
            String requestedField = safe(plan.requestedField());
            if ("customers".equalsIgnoreCase(requestedField) || "list".equalsIgnoreCase(requestedField)) {
                return customersByProductPlan(plan, context);
            }
            return null;
        }
        if ("top_by_order_count".equalsIgnoreCase(selectorType)) {
            return mostLoyalCustomers(plan.asStructuredQueryFallback(), context);
        }
        if ("top_by_spend".equalsIgnoreCase(selectorType)) {
            return topSpendingCustomers(plan.asStructuredQueryFallback(), context);
        }
        return null;
    }

    private QuerySpec customersByProductPlan(Text2SqlPlan plan, ExecutionContext context) {
        if (!isCorporateScope(context)) {
            return null;
        }
        String productName = resolveEntityName(plan);
        if (productName == null || productName.isBlank()) {
            return null;
        }
        MapSqlParameterSource params = basePlanParams(plan, context);
        String productMatch = buildProductMatchClause("p", productName, params);
        params.addValue("limit", limit(plan.limit(), 10));
        return new QuerySpec("""
            SELECT COALESCE(NULLIF(TRIM(CONCAT(COALESCE(u.first_name, ''), ' ', COALESCE(u.last_name, ''))), ''), CONCAT('Customer #', o.user_id)) AS customer_name,
                   COUNT(DISTINCT o.id) AS order_count,
                   COALESCE(SUM(oi.line_total), 0) AS total_spend
            FROM orders o
            JOIN order_items oi ON oi.order_id = o.id
            JOIN products p ON p.id = oi.product_id
            LEFT JOIN users u ON u.id = o.user_id
            WHERE oi.store_id = :storeId
              AND %s
              AND (:startAt IS NULL OR o.created_at >= :startAt)
              AND (:endAt IS NULL OR o.created_at < :endAt)
            GROUP BY o.user_id, customer_name
            ORDER BY order_count DESC, total_spend DESC
            LIMIT :limit
            """.formatted(productMatch), params);
    }

    private QuerySpec orderPlan(Text2SqlPlan plan, ExecutionContext context) {
        String selectorType = plan.selectorType();
        String requestedField = safe(plan.requestedField());
        String orderScope = orderScopePredicate(context, "o", "oi");

        if ("latest".equalsIgnoreCase(selectorType)
            && ("order_details".equalsIgnoreCase(requestedField) || "list".equalsIgnoreCase(requestedField)
                || "status".equalsIgnoreCase(requestedField) || "summary".equalsIgnoreCase(requestedField))) {
            MapSqlParameterSource params = basePlanParams(plan, context);
            params.addValue("limit", limit(plan.limit(), 5));
            return new QuerySpec("""
                SELECT o.id,
                       o.order_number,
                       o.created_at,
                       o.status,
                       o.payment_status,
                       o.shipped_at,
                       o.delivered_at,
                       COALESCE(NULLIF(o.shipping_city, ''), o.billing_city) AS shipping_city,
                       o.currency,
                       COALESCE(NULLIF(TRIM(CONCAT(COALESCE(u.first_name, ''), ' ', COALESCE(u.last_name, ''))), ''), CONCAT('Customer #', o.user_id)) AS customer_name,
                       COALESCE(SUM(oi.line_total), 0) AS order_total
                FROM orders o
                JOIN order_items oi ON oi.order_id = o.id
                LEFT JOIN users u ON u.id = o.user_id
                WHERE %s
                  AND (:startAt IS NULL OR o.created_at >= :startAt)
                  AND (:endAt IS NULL OR o.created_at < :endAt)
                GROUP BY o.id, o.order_number, o.created_at, o.status, o.payment_status, o.shipped_at, o.delivered_at, shipping_city, o.currency, customer_name
                ORDER BY o.created_at DESC
                LIMIT :limit
                """.formatted(orderScope), params);
        }
        if ("highest_value".equalsIgnoreCase(selectorType)
            && ("order_details".equalsIgnoreCase(requestedField) || "order_total".equalsIgnoreCase(requestedField)
                || "list".equalsIgnoreCase(requestedField) || "status".equalsIgnoreCase(requestedField)
                || "summary".equalsIgnoreCase(requestedField))) {
            MapSqlParameterSource params = basePlanParams(plan, context);
            params.addValue("limit", limit(plan.limit(), 5));
            return new QuerySpec("""
                SELECT o.id,
                       o.order_number,
                       o.created_at,
                       o.status,
                       o.payment_status,
                       o.shipped_at,
                       o.delivered_at,
                       COALESCE(NULLIF(o.shipping_city, ''), o.billing_city) AS shipping_city,
                       o.currency,
                       COALESCE(NULLIF(TRIM(CONCAT(COALESCE(u.first_name, ''), ' ', COALESCE(u.last_name, ''))), ''), CONCAT('Customer #', o.user_id)) AS customer_name,
                       COALESCE(SUM(oi.line_total), 0) AS order_total
                FROM orders o
                JOIN order_items oi ON oi.order_id = o.id
                LEFT JOIN users u ON u.id = o.user_id
                WHERE %s
                  AND (:startAt IS NULL OR o.created_at >= :startAt)
                  AND (:endAt IS NULL OR o.created_at < :endAt)
                GROUP BY o.id, o.order_number, o.created_at, o.status, o.payment_status, o.shipped_at, o.delivered_at, shipping_city, o.currency, customer_name
                ORDER BY order_total DESC, o.created_at DESC
                LIMIT :limit
                """.formatted(orderScope), params);
        }
        if ("explicit_order".equalsIgnoreCase(selectorType)
            && ("status".equalsIgnoreCase(requestedField) || "summary".equalsIgnoreCase(requestedField))) {
            return explicitOrderSummaryPlan(plan, context, orderScope);
        }
        if ("explicit_order".equalsIgnoreCase(selectorType)
            && "order_details".equalsIgnoreCase(requestedField)) {
            String orderNumber = resolveEntityName(plan);
            if (orderNumber == null || orderNumber.isBlank()) {
                return null;
            }
            MapSqlParameterSource params = basePlanParams(plan, context);
            params.addValue("orderNumber", normalize(orderNumber));
            return new QuerySpec("""
                SELECT o.id,
                       o.order_number,
                       o.created_at,
                       o.status,
                       o.payment_status,
                       o.shipped_at,
                       o.delivered_at,
                       COALESCE(NULLIF(o.shipping_city, ''), o.billing_city) AS shipping_city,
                       o.currency,
                       p.name AS product_name,
                       oi.quantity,
                       oi.unit_price,
                       oi.line_total,
                       COALESCE(NULLIF(TRIM(CONCAT(COALESCE(u.first_name, ''), ' ', COALESCE(u.last_name, ''))), ''), CONCAT('Customer #', o.user_id)) AS customer_name
                FROM orders o
                JOIN order_items oi ON oi.order_id = o.id
                JOIN products p ON p.id = oi.product_id
                LEFT JOIN users u ON u.id = o.user_id
                WHERE %s
                  AND LOWER(o.order_number) = :orderNumber
                  AND (:startAt IS NULL OR o.created_at >= :startAt)
                  AND (:endAt IS NULL OR o.created_at < :endAt)
                ORDER BY oi.id
                """.formatted(orderScope), params);
        }
        if ("explicit_product".equalsIgnoreCase(selectorType)
            && ("order_count".equalsIgnoreCase(requestedField) || "summary".equalsIgnoreCase(requestedField))) {
            String productName = resolveEntityName(plan);
            if (productName == null || productName.isBlank()) {
                return null;
            }
            MapSqlParameterSource params = basePlanParams(plan, context);
            String productMatch = buildProductMatchClause("p", productName, params);
            return new QuerySpec("""
                SELECT p.name AS product_name,
                       COUNT(DISTINCT o.id) AS order_count,
                       COALESCE(SUM(oi.quantity), 0) AS quantity_purchased,
                       COALESCE(SUM(oi.line_total), 0) AS total_spend,
                       COALESCE(MAX(o.currency), 'USD') AS currency
                FROM orders o
                JOIN order_items oi ON oi.order_id = o.id
                JOIN products p ON p.id = oi.product_id
                WHERE %s
                  AND %s
                  AND (:startAt IS NULL OR o.created_at >= :startAt)
                  AND (:endAt IS NULL OR o.created_at < :endAt)
                GROUP BY p.id, p.name
                ORDER BY order_count DESC, quantity_purchased DESC, total_spend DESC
                LIMIT 1
                """.formatted(orderScope, productMatch), params);
        }
        if ("payment_status".equalsIgnoreCase(selectorType)
            && ("order_details".equalsIgnoreCase(requestedField) || "list".equalsIgnoreCase(requestedField)
                || "status".equalsIgnoreCase(requestedField) || "summary".equalsIgnoreCase(requestedField))) {
            return orderStatusFilteredPlan(plan, context, "payment_status");
        }
        if ("order_status".equalsIgnoreCase(selectorType)
            && ("order_details".equalsIgnoreCase(requestedField) || "list".equalsIgnoreCase(requestedField)
                || "status".equalsIgnoreCase(requestedField) || "summary".equalsIgnoreCase(requestedField))) {
            return orderStatusFilteredPlan(plan, context, "status");
        }
        if ("all".equalsIgnoreCase(selectorType) && "order_count".equalsIgnoreCase(requestedField)) {
            MapSqlParameterSource params = basePlanParams(plan, context);
            return new QuerySpec("""
                SELECT COUNT(DISTINCT o.id) AS order_count
                FROM orders o
                JOIN order_items oi ON oi.order_id = o.id
                WHERE %s
                  AND (:startAt IS NULL OR o.created_at >= :startAt)
                  AND (:endAt IS NULL OR o.created_at < :endAt)
                """.formatted(orderScope), params);
        }
        if ("all".equalsIgnoreCase(selectorType) && "order_total".equalsIgnoreCase(requestedField)) {
            MapSqlParameterSource params = basePlanParams(plan, context);
            return new QuerySpec("""
                SELECT COALESCE(SUM(oi.line_total), 0) AS order_total,
                       COALESCE(MAX(o.currency), 'USD') AS currency
                FROM orders o
                JOIN order_items oi ON oi.order_id = o.id
                WHERE %s
                  AND (:startAt IS NULL OR o.created_at >= :startAt)
                  AND (:endAt IS NULL OR o.created_at < :endAt)
                """.formatted(orderScope), params);
        }
        return null;
    }

    private QuerySpec storePlan(Text2SqlPlan plan, ExecutionContext context) {
        if (isCorporateScope(context)) {
            return null;
        }
        String selectorType = safe(plan.selectorType());
        String requestedField = safe(plan.requestedField());
        if ("top_by_spend".equalsIgnoreCase(selectorType)
            && ("summary".equalsIgnoreCase(requestedField) || "list".equalsIgnoreCase(requestedField))) {
            return favoriteStorePlan(plan, context);
        }
        if ("all".equalsIgnoreCase(selectorType)
            && ("list".equalsIgnoreCase(requestedField) || "summary".equalsIgnoreCase(requestedField))) {
            return visitedStoresPlan(plan, context);
        }
        return null;
    }

    private QuerySpec explicitOrderSummaryPlan(Text2SqlPlan plan, ExecutionContext context, String orderScope) {
        String orderNumber = resolveEntityName(plan);
        if (orderNumber == null || orderNumber.isBlank()) {
            return null;
        }
        MapSqlParameterSource params = basePlanParams(plan, context);
        params.addValue("orderNumber", normalize(orderNumber));
        return new QuerySpec("""
            SELECT o.id,
                   o.order_number,
                   o.created_at,
                   o.status,
                   o.payment_status,
                   o.shipped_at,
                   o.delivered_at,
                   COALESCE(NULLIF(o.shipping_city, ''), o.billing_city) AS shipping_city,
                   o.currency,
                   COALESCE(NULLIF(TRIM(CONCAT(COALESCE(u.first_name, ''), ' ', COALESCE(u.last_name, ''))), ''), CONCAT('Customer #', o.user_id)) AS customer_name,
                   COUNT(oi.id) AS item_count,
                   COALESCE(SUM(oi.quantity), 0) AS quantity_total,
                   COALESCE(SUM(oi.line_total), 0) AS order_total
            FROM orders o
            JOIN order_items oi ON oi.order_id = o.id
            LEFT JOIN users u ON u.id = o.user_id
            WHERE %s
              AND LOWER(o.order_number) = :orderNumber
              AND (:startAt IS NULL OR o.created_at >= :startAt)
              AND (:endAt IS NULL OR o.created_at < :endAt)
            GROUP BY o.id, o.order_number, o.created_at, o.status, o.payment_status, o.shipped_at, o.delivered_at, shipping_city, o.currency, customer_name
            LIMIT 1
            """.formatted(orderScope), params);
    }

    private QuerySpec favoriteStorePlan(Text2SqlPlan plan, ExecutionContext context) {
        MapSqlParameterSource params = basePlanParams(plan, context);
        params.addValue("limit", 1);
        return new QuerySpec("""
            SELECT s.id AS store_id,
                   s.name AS store_name,
                   COUNT(DISTINCT o.id) AS order_count,
                   COALESCE(SUM(oi.quantity), 0) AS quantity_purchased,
                   COALESCE(SUM(oi.line_total), 0) AS total_spend,
                   COALESCE(MAX(o.currency), 'USD') AS currency
            FROM orders o
            JOIN order_items oi ON oi.order_id = o.id
            JOIN stores s ON s.id = oi.store_id
            WHERE o.user_id = :userId
              AND (:startAt IS NULL OR o.created_at >= :startAt)
              AND (:endAt IS NULL OR o.created_at < :endAt)
            GROUP BY s.id, s.name
            ORDER BY total_spend DESC, order_count DESC, store_name ASC
            LIMIT :limit
            """, params);
    }

    private QuerySpec visitedStoresPlan(Text2SqlPlan plan, ExecutionContext context) {
        MapSqlParameterSource params = basePlanParams(plan, context);
        params.addValue("limit", limit(plan.limit(), 10));
        return new QuerySpec("""
            SELECT s.id AS store_id,
                   s.name AS store_name,
                   COUNT(DISTINCT o.id) AS order_count,
                   COALESCE(SUM(oi.quantity), 0) AS quantity_purchased,
                   COALESCE(SUM(oi.line_total), 0) AS total_spend,
                   COALESCE(MAX(o.currency), 'USD') AS currency,
                   MAX(o.created_at) AS last_order_at
            FROM orders o
            JOIN order_items oi ON oi.order_id = o.id
            JOIN stores s ON s.id = oi.store_id
            WHERE o.user_id = :userId
              AND (:startAt IS NULL OR o.created_at >= :startAt)
              AND (:endAt IS NULL OR o.created_at < :endAt)
            GROUP BY s.id, s.name
            ORDER BY total_spend DESC, order_count DESC, last_order_at DESC, store_name ASC
            LIMIT :limit
            """, params);
    }

    private QuerySpec orderStatusFilteredPlan(Text2SqlPlan plan, ExecutionContext context, String fieldName) {
        String statusValue = findFilterValue(plan, fieldName);
        if (statusValue == null || statusValue.isBlank()) {
            return null;
        }
        MapSqlParameterSource params = basePlanParams(plan, context);
        params.addValue("statusValue", statusValue.toUpperCase(Locale.ROOT));
        params.addValue("limit", limit(plan.limit(), 10));
        String orderScope = orderScopePredicate(context, "o", "oi");
        return new QuerySpec("""
            SELECT o.id,
                   o.order_number,
                   o.created_at,
                   o.status,
                   o.payment_status,
                   o.shipped_at,
                   o.delivered_at,
                   COALESCE(NULLIF(o.shipping_city, ''), o.billing_city) AS shipping_city,
                   o.currency,
                   COALESCE(NULLIF(TRIM(CONCAT(COALESCE(u.first_name, ''), ' ', COALESCE(u.last_name, ''))), ''), CONCAT('Customer #', o.user_id)) AS customer_name,
                   COALESCE(SUM(oi.line_total), 0) AS order_total
            FROM orders o
            JOIN order_items oi ON oi.order_id = o.id
            LEFT JOIN users u ON u.id = o.user_id
            WHERE %s
              AND %s = :statusValue
              AND (:startAt IS NULL OR o.created_at >= :startAt)
              AND (:endAt IS NULL OR o.created_at < :endAt)
            GROUP BY o.id, o.order_number, o.created_at, o.status, o.payment_status, o.shipped_at, o.delivered_at, shipping_city, o.currency, customer_name
            ORDER BY o.created_at DESC
            LIMIT :limit
            """.formatted(orderScope, "payment_status".equals(fieldName) ? "o.payment_status" : "o.status"), params);
    }

    private QuerySpec analyticsPlan(Text2SqlPlan plan, ExecutionContext context) {
        String selectorType = safe(plan.selectorType());
        String requestedField = safe(plan.requestedField());
        if ("comparison_ratio".equalsIgnoreCase(selectorType) && "summary".equalsIgnoreCase(requestedField)) {
            return comparisonRatioPlan(plan, context);
        }
        if ("category_product_count".equalsIgnoreCase(selectorType)
            && ("summary".equalsIgnoreCase(requestedField) || "list".equalsIgnoreCase(requestedField))) {
            return categoryProductCountPlan(plan, context);
        }
        return null;
    }

    private QuerySpec categoryProductCountPlan(Text2SqlPlan plan, ExecutionContext context) {
        MapSqlParameterSource params = new MapSqlParameterSource()
            .addValue("storeId", context.storeId())
            .addValue("limit", limit(plan.limit(), 10));
        String productScope = productScopePredicate(context, "p");
        return new QuerySpec("""
            SELECT COALESCE(c.name, 'Diger') AS category_name,
                   COUNT(p.id) AS product_count
            FROM products p
            LEFT JOIN categories c ON c.id = p.category_id
            WHERE %s
            GROUP BY category_name
            ORDER BY product_count DESC, category_name ASC
            LIMIT :limit
            """.formatted(productScope), params);
    }

    private QuerySpec comparisonRatioPlan(Text2SqlPlan plan, ExecutionContext context) {
        String leftSelector = findFilterValue(plan, "left_selector");
        String rightSelector = findFilterValue(plan, "right_selector");
        String targetField = findFilterValue(plan, "target_field");
        if (!isSupportedComparisonSelector(leftSelector) || !isSupportedComparisonSelector(rightSelector)) {
            return null;
        }

        String fieldExpression = comparisonFieldExpression(targetField, "p");
        if (fieldExpression == null) {
            return null;
        }

        MapSqlParameterSource params = basePlanParams(plan, context);
        params.addValue("leftSelector", safe(leftSelector));
        params.addValue("rightSelector", safe(rightSelector));
        params.addValue("targetField", safe(targetField));

        return new QuerySpec("""
            WITH left_product AS (
                %s
            ),
            right_product AS (
                %s
            )
            SELECT lp.name AS left_product_name,
                   lp.field_value AS left_value,
                   rp.name AS right_product_name,
                   rp.field_value AS right_value,
                   CASE
                       WHEN rp.field_value IS NULL OR rp.field_value = 0 THEN NULL
                       ELSE lp.field_value / rp.field_value
                   END AS ratio,
                   COALESCE(lp.currency, rp.currency, 'USD') AS currency,
                   :leftSelector AS left_selector,
                   :rightSelector AS right_selector,
                   :targetField AS target_field
            FROM left_product lp
            CROSS JOIN right_product rp
            """.formatted(
                singleProductSelectorSql(leftSelector, fieldExpression, context),
                singleProductSelectorSql(rightSelector, fieldExpression, context)
            ), params);
    }

    private boolean isSupportedComparisonSelector(String selectorType) {
        return switch (safe(selectorType).toLowerCase(Locale.ROOT)) {
            case "top_selling", "lowest_selling", "top_rated", "low_rated",
                 "highest_price", "lowest_price", "highest_stock", "lowest_stock" -> true;
            default -> false;
        };
    }

    private String comparisonFieldExpression(String targetField, String productAlias) {
        return switch (safe(targetField).toLowerCase(Locale.ROOT)) {
            case "price" -> productAlias + ".price";
            case "rating" -> productAlias + ".average_rating";
            case "stock" -> productAlias + ".stock_quantity";
            case "review_count" -> productAlias + ".review_count";
            default -> null;
        };
    }

    private String singleProductSelectorSql(String selectorType, String fieldExpression, ExecutionContext context) {
        String normalizedSelector = safe(selectorType).toLowerCase(Locale.ROOT);
        if ("top_selling".equals(normalizedSelector) || "lowest_selling".equals(normalizedSelector)) {
            String orderScope = orderScopePredicate(context, "o", "oi");
            String sortDirection = "top_selling".equals(normalizedSelector) ? "DESC" : "ASC";
            return """
                SELECT p.name,
                       %s AS field_value,
                       p.currency,
                       SUM(oi.quantity) AS quantity_sold,
                       SUM(oi.line_total) AS revenue
                FROM order_items oi
                JOIN orders o ON o.id = oi.order_id
                JOIN products p ON p.id = oi.product_id
                WHERE %s
                  AND (:startAt IS NULL OR o.created_at >= :startAt)
                  AND (:endAt IS NULL OR o.created_at < :endAt)
                GROUP BY p.id, p.name, p.currency, %s
                ORDER BY quantity_sold %s, revenue %s
                LIMIT 1
                """.formatted(fieldExpression, orderScope, fieldExpression, sortDirection, sortDirection);
        }

        String productScope = productScopePredicate(context, "p");
        String orderBy = switch (normalizedSelector) {
            case "top_rated" -> "p.average_rating DESC, p.review_count DESC, p.name ASC";
            case "low_rated" -> "p.average_rating ASC, p.review_count DESC, p.name ASC";
            case "highest_price" -> "p.price DESC, p.name ASC";
            case "lowest_price" -> "p.price ASC, p.name ASC";
            case "highest_stock" -> "p.stock_quantity DESC, p.name ASC";
            case "lowest_stock" -> "p.stock_quantity ASC, p.name ASC";
            default -> null;
        };
        if (orderBy == null) {
            return null;
        }
        return """
            SELECT p.name,
                   %s AS field_value,
                   p.currency
            FROM products p
            WHERE %s
            ORDER BY %s
            LIMIT 1
            """.formatted(fieldExpression, productScope, orderBy);
    }

    private MapSqlParameterSource baseParams(StructuredQuery query, ExecutionContext context) {
        QueryWindow window = resolveQueryWindow(query == null ? null : query.timeScope());
        return new MapSqlParameterSource()
            .addValue("storeId", context.storeId())
            .addValue("userId", context.userId())
            .addValue("startAt", window == null ? null : window.startInclusive())
            .addValue("endAt", window == null ? null : window.endExclusive());
    }

    private MapSqlParameterSource basePlanParams(Text2SqlPlan plan, ExecutionContext context) {
        QueryWindow window = resolveQueryWindow(plan == null ? null : plan.timeScope());
        return new MapSqlParameterSource()
            .addValue("storeId", context.storeId())
            .addValue("userId", context.userId())
            .addValue("startAt", window == null ? null : window.startInclusive())
            .addValue("endAt", window == null ? null : window.endExclusive())
            .addValue("limit", limit(plan == null ? null : plan.limit(), 5));
    }

    private boolean isCorporateScope(ExecutionContext context) {
        return context != null && Boolean.TRUE.equals(context.corporateUser()) && context.storeId() != null;
    }

    private String orderScopePredicate(ExecutionContext context, String orderAlias, String orderItemAlias) {
        if (isCorporateScope(context)) {
            return orderItemAlias + ".store_id = :storeId";
        }
        return orderAlias + ".user_id = :userId";
    }

    private String productScopePredicate(ExecutionContext context, String productAlias) {
        if (isCorporateScope(context)) {
            return productAlias + ".store_id = :storeId";
        }
        return "(" + productAlias + ".is_active = true OR " + productAlias + ".is_active IS NULL)";
    }

    private String buildProductMatchClause(String productAlias, String rawProductName, MapSqlParameterSource params) {
        List<String> tokens = productSearchTokens(rawProductName);
        if (tokens.isEmpty()) {
            params.addValue("productNamePattern", "%" + normalize(rawProductName) + "%");
            return "LOWER(" + productAlias + ".name) LIKE :productNamePattern";
        }

        StringBuilder clause = new StringBuilder();
        for (int index = 0; index < tokens.size(); index++) {
            String paramName = "productToken" + index;
            params.addValue(paramName, "%" + tokens.get(index) + "%");
            if (index > 0) {
                clause.append(" AND ");
            }
            clause.append("LOWER(").append(productAlias).append(".name) LIKE :").append(paramName);
        }
        return clause.toString();
    }

    private void appendNumericProductFilterClause(
        StringBuilder whereClause,
        MapSqlParameterSource params,
        Text2SqlPlan plan,
        String filterField,
        String sqlField
    ) {
        if (plan == null || plan.filters() == null) {
            return;
        }
        int filterIndex = 0;
        for (PlanFilter filter : plan.filters()) {
            if (filter == null || filter.field() == null || filter.value() == null || filter.value().isBlank()) {
                continue;
            }
            if (!filterField.equalsIgnoreCase(filter.field())) {
                continue;
            }
            Double numericValue = parseDouble(filter.value());
            if (numericValue == null) {
                continue;
            }
            String paramName = filterField + "Filter" + filterIndex++;
            params.addValue(paramName, numericValue);
            String operator = switch (safe(filter.operator()).toLowerCase(Locale.ROOT)) {
                case "lt", "lte" -> "<=";
                case "gt", "gte" -> ">=";
                case "eq" -> "=";
                default -> null;
            };
            if (operator == null) {
                continue;
            }
            whereClause.append("\n  AND ").append(sqlField).append(" ").append(operator).append(" :").append(paramName);
        }
    }

    private void appendTextProductFilterClause(
        StringBuilder whereClause,
        MapSqlParameterSource params,
        Text2SqlPlan plan,
        String filterField,
        String sqlField
    ) {
        if (plan == null || plan.filters() == null) {
            return;
        }
        int filterIndex = 0;
        for (PlanFilter filter : plan.filters()) {
            if (filter == null || filter.field() == null || filter.value() == null || filter.value().isBlank()) {
                continue;
            }
            if (!filterField.equalsIgnoreCase(filter.field())) {
                continue;
            }
            String paramName = filterField + "TextFilter" + filterIndex++;
            String operator = safe(filter.operator()).toLowerCase(Locale.ROOT);
            if ("eq".equals(operator)) {
                params.addValue(paramName, normalize(filter.value()));
                whereClause.append("\n  AND LOWER(").append(sqlField).append(") = :").append(paramName);
                continue;
            }
            if ("contains".equals(operator) || "in".equals(operator)) {
                params.addValue(paramName, "%" + normalize(filter.value()) + "%");
                whereClause.append("\n  AND LOWER(").append(sqlField).append(") LIKE :").append(paramName);
            }
        }
    }

    private void appendCategoryOrProductFamilyFilterClause(
        StringBuilder whereClause,
        MapSqlParameterSource params,
        Text2SqlPlan plan,
        String categorySqlField,
        String productNameSqlField
    ) {
        if (plan == null || plan.filters() == null) {
            return;
        }
        int filterIndex = 0;
        for (PlanFilter filter : plan.filters()) {
            if (filter == null || filter.field() == null || filter.value() == null || filter.value().isBlank()) {
                continue;
            }
            if (!"category_name".equalsIgnoreCase(filter.field())) {
                continue;
            }
            String operator = safe(filter.operator()).toLowerCase(Locale.ROOT);
            if (!"eq".equals(operator) && !"contains".equals(operator) && !"in".equals(operator)) {
                continue;
            }
            List<String> terms = expandProductFamilyTerms(filter.value());
            if (terms.isEmpty()) {
                continue;
            }
            List<String> clauses = new ArrayList<>();
            for (int termIndex = 0; termIndex < terms.size(); termIndex++) {
                String categoryParam = "categoryNameFilter" + filterIndex + "_" + termIndex;
                String productParam = "categoryProductFilter" + filterIndex + "_" + termIndex;
                String term = terms.get(termIndex);
                params.addValue(categoryParam, "%" + term + "%");
                params.addValue(productParam, "%" + term + "%");
                clauses.add("LOWER(" + categorySqlField + ") LIKE :" + categoryParam);
                clauses.add("LOWER(" + productNameSqlField + ") LIKE :" + productParam);
            }
            whereClause.append("\n  AND (").append(String.join(" OR ", clauses)).append(")");
            filterIndex++;
        }
    }

    private Double parseDouble(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Double.parseDouble(value.replace(',', '.').trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private List<String> expandProductFamilyTerms(String rawValue) {
        if (rawValue == null || rawValue.isBlank()) {
            return List.of();
        }
        LinkedHashSet<String> terms = new LinkedHashSet<>();
        String normalized = normalize(rawValue).trim();
        String canonical = canonicalSearchTerm(normalized);
        terms.add(normalized);
        if (canonical.endsWith("ler") || canonical.endsWith("lar")) {
            terms.add(canonical.substring(0, canonical.length() - 3));
        }
        if (canonical.contains("klavye") || canonical.contains("keyboard")) {
            terms.add("klavye");
            terms.add("keyboard");
        }
        if (canonical.contains("fare") || canonical.contains("mouse") || canonical.contains("mice")) {
            terms.add("fare");
            terms.add("mouse");
        }
        if (canonical.contains("monitor") || canonical.contains("display")) {
            terms.add("monitor");
            terms.add("display");
        }
        if (canonical.contains("ekran kart") || canonical.contains("graphics card") || canonical.contains("gpu") || canonical.contains("video card")) {
            terms.add("ekran karti");
            terms.add("graphics card");
            terms.add("video card");
            terms.add("gpu");
        }
        if (canonical.contains("kulaklik") || canonical.contains("headphone") || canonical.contains("headset") || canonical.contains("earbud")) {
            terms.add("kulaklik");
            terms.add("headphone");
            terms.add("headset");
            terms.add("earbud");
        }
        if (canonical.contains("mikrofon") || canonical.contains("microphone")) {
            terms.add("mikrofon");
            terms.add("microphone");
        }
        if (canonical.contains("jean") || canonical.contains("kot") || canonical.contains("pantolon") || canonical.contains("pants") || canonical.contains("trouser")) {
            terms.add("jean");
            terms.add("jeans");
            terms.add("kot");
            terms.add("pantolon");
            terms.add("pants");
            terms.add("trouser");
        }
        if (canonical.contains("ayakkabi") || canonical.contains("sneaker") || canonical.contains("shoe")) {
            terms.add("ayakkabi");
            terms.add("sneaker");
            terms.add("shoe");
            terms.add("shoes");
        }
        if (canonical.contains("tisort") || canonical.contains("tshirt") || canonical.contains("tee") || canonical.contains("gomlek") || canonical.contains("shirt")) {
            terms.add("tisort");
            terms.add("tshirt");
            terms.add("tee");
            terms.add("gomlek");
            terms.add("shirt");
        }
        return terms.stream()
            .map(String::trim)
            .map(this::normalize)
            .filter(term -> !term.isBlank())
            .distinct()
            .limit(8)
            .toList();
    }

    private List<String> productSearchTokens(String rawProductName) {
        if (rawProductName == null || rawProductName.isBlank()) {
            return List.of();
        }
        return List.of(normalize(rawProductName).split("[^a-z0-9]+")).stream()
            .map(String::trim)
            .filter(token -> token.length() >= 2)
            .filter(token -> !List.of(
                "urun", "urunu", "urunun", "urunune", "gelen", "yorum", "yorumlar", "yorumlari",
                "fiyat", "fiyati", "puan", "puani", "rating", "stok", "stock", "alan", "kisiler",
                "goster", "gosterir", "aldim", "aldigim", "aldi", "aldi", "with"
            ).contains(token))
            .distinct()
            .limit(8)
            .toList();
    }

    private QueryWindow resolveQueryWindow(String timeScope) {
        if (timeScope == null || timeScope.isBlank() || "unknown".equalsIgnoreCase(timeScope) || "all".equalsIgnoreCase(timeScope)) {
            return null;
        }
        LocalDate today = LocalDate.now();
        return switch (timeScope) {
            case "today" -> new QueryWindow(today.atStartOfDay(), today.plusDays(1).atStartOfDay());
            case "this_week", "week" -> {
                LocalDate start = today.minusDays(today.getDayOfWeek().getValue() - 1L);
                yield new QueryWindow(start.atStartOfDay(), start.plusWeeks(1).atStartOfDay());
            }
            case "this_month", "month" -> {
                LocalDate start = today.withDayOfMonth(1);
                yield new QueryWindow(start.atStartOfDay(), start.plusMonths(1).atStartOfDay());
            }
            case "this_year", "year" -> {
                LocalDate start = today.withDayOfYear(1);
                yield new QueryWindow(start.atStartOfDay(), start.plusYears(1).atStartOfDay());
            }
            default -> null;
        };
    }

    private int limit(Integer value, int fallback) {
        if (value == null || value <= 0) {
            return fallback;
        }
        return Math.min(value, 50);
    }

    private String safe(String value) {
        return value == null ? "unknown" : value;
    }

    private String defaultJson(String value) {
        return value == null || value.isBlank() ? "{}" : value;
    }

    private String normalize(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT);
    }

    private String canonicalSearchTerm(String value) {
        return normalize(value)
            .replace('ı', 'i')
            .replace('İ', 'i')
            .replace('ş', 's')
            .replace('Ş', 's')
            .replace('ğ', 'g')
            .replace('Ğ', 'g')
            .replace('ü', 'u')
            .replace('Ü', 'u')
            .replace('ö', 'o')
            .replace('Ö', 'o')
            .replace('ç', 'c')
            .replace('Ç', 'c');
    }

    private String resolveEntityName(Text2SqlPlan plan) {
        if (plan == null) {
            return null;
        }
        if (plan.entityName() != null && !plan.entityName().isBlank()) {
            return plan.entityName();
        }
        if (plan.filters() == null) {
            return null;
        }
        for (PlanFilter filter : plan.filters()) {
            if (filter == null || filter.value() == null || filter.value().isBlank()) {
                continue;
            }
            if ("product_name".equalsIgnoreCase(filter.field()) || "customer_name".equalsIgnoreCase(filter.field())) {
                return filter.value();
            }
        }
        return null;
    }

    private String findFilterValue(Text2SqlPlan plan, String fieldName) {
        if (plan == null || plan.filters() == null || fieldName == null || fieldName.isBlank()) {
            return null;
        }
        for (PlanFilter filter : plan.filters()) {
            if (filter == null || filter.field() == null || filter.value() == null) {
                continue;
            }
            if (fieldName.equalsIgnoreCase(filter.field())) {
                return filter.value();
            }
        }
        return null;
    }

    private record QuerySpec(String sql, MapSqlParameterSource params) {
    }

    private record QueryWindow(LocalDateTime startInclusive, LocalDateTime endExclusive) {
    }

    private record StructuredQuery(
        String intent,
        String entity_type,
        String customer_name,
        String resource,
        String operation,
        String time_scope,
        Integer limit,
        String metric,
        List<String> fields,
        boolean aggregate,
        Text2SqlPlan text2sql_plan
    ) {
        public String customerName() {
            return customer_name;
        }

        public String timeScope() {
            return time_scope;
        }

        public String operation() {
            return operation;
        }

        public Text2SqlPlan text2SqlPlan() {
            return text2sql_plan;
        }
    }

    private record Text2SqlPlan(
        String resource,
        Selector selector,
        String requested_field,
        String time_scope,
        Integer limit,
        String entity_name,
        String entity_type,
        List<String> include_fields,
        List<PlanFilter> filters,
        Boolean aggregate,
        String reasoning
    ) {
        public String requestedField() {
            return requested_field;
        }

        public String timeScope() {
            return time_scope;
        }

        public String entityName() {
            return entity_name;
        }

        public String selectorType() {
            return selector == null ? "unknown" : selector.type();
        }

        public StructuredQuery asStructuredQueryFallback() {
            return new StructuredQuery(
                "unknown",
                entity_type,
                null,
                resource,
                "list",
                time_scope,
                limit,
                selector == null ? "unknown" : selector.metric(),
                include_fields == null ? List.of() : include_fields,
                Boolean.TRUE.equals(aggregate),
                this
            );
        }
    }

    private record Selector(String type, String metric, String direction) {
    }

    private record PlanFilter(String field, String operator, String value) {
    }

    private record ExecutionContext(
        Long userId,
        Long storeId,
        Boolean corporateUser,
        String roleType,
        String scope
    ) {
    }
}
