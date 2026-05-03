package com.ecommerce.backend.DTO.response;

public record OrderItemResponse(
    Long productId,
    String productImageUrl,
    String productName,
    String productSku,
    Integer quantity,
    Double unitPrice
) {
}
