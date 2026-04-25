package com.ecommerce.backend;

import java.util.List;

import lombok.Data;

@Data
public class OrderRequest {
    private Long userId;
    private Double grandTotal;
    private String currency;
    private String shippingFullName;
    private String shippingAddressLine1;
    private String shippingCity;
    private List<OrderItemRequest> items; // Siparişin içindeki ürünler
}