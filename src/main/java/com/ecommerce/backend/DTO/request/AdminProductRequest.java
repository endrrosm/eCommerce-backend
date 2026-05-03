package com.ecommerce.backend.DTO.request;

import java.math.BigDecimal;

import lombok.Data;

@Data
public class AdminProductRequest {
    private Long storeId;
    private Long categoryId;
    private String sku;
    private String name;
    private String shortDescription;
    private String brand;
    private BigDecimal price;
    private Integer stockQuantity;
    private Integer lowStockThreshold;
    private String currency;
    private Boolean isActive;
    private String imageUrl;
}
