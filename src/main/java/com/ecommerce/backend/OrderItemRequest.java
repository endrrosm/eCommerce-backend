package com.ecommerce.backend;

import lombok.Data;

@Data
public class OrderItemRequest {
    private Long productId;
    private String productSku;
    private String productName;
    private String productImageUrl;
    private Integer quantity;
    private Double unitPrice;
    private Double lineTotal;
}
