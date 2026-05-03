package com.ecommerce.backend.DTO.response;

import java.math.BigDecimal;

public record AdminProductResponse(
    Long id,
    Long storeId,
    String storeName,
    Long categoryId,
    String categoryName,
    String sku,
    String slug,
    String name,
    String shortDescription,
    String brand,
    BigDecimal price,
    Integer stockQuantity,
    Integer lowStockThreshold,
    String currency,
    Boolean isActive,
    String imageUrl
) {}
