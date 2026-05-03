package com.ecommerce.backend.DTO.request;

import java.util.List;

import lombok.Data;

@Data
public class OrderRequest {
    private Long userId;
    private Double grandTotal;
    private String currency;
    private String customerEmail;
    private String shippingFullName;
    private String shippingAddressLine1;
    private String shippingCity;
    private String paymentMethod;
    private String paymentStatus;
    private String notes;
    private List<OrderItemRequest> items;
}
