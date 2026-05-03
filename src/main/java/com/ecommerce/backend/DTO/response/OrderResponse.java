package com.ecommerce.backend.DTO.response;

import java.time.LocalDateTime;
import java.util.List;

public record OrderResponse(
    String orderNumber,
    LocalDateTime createdAt,
    Double grandTotal,
    String status,
    String paymentStatus,
    String customerNotice,
    List<OrderItemResponse> items
) {
}
