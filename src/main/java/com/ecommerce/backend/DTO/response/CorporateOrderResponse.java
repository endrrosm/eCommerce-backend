package com.ecommerce.backend.DTO.response;

import java.time.LocalDateTime;

public record CorporateOrderResponse(
    Long id,
    String orderNumber,
    String customerName,
    String customerEmail,
    String shippingCity,
    String status,
    Double grandTotal,
    String currency,
    LocalDateTime createdAt,
    Integer itemCount,
    String itemSummary
) {}
