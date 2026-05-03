package com.ecommerce.backend.DTO.request;

import lombok.Data;

@Data
public class OrderItemRequest {
    private Long productId;
    private Integer quantity;
    private Double unitPrice;
    private Double lineTotal;
}
