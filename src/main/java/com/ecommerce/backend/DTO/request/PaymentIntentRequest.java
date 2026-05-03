package com.ecommerce.backend.DTO.request;

import lombok.Data;

@Data
public class PaymentIntentRequest {
    private Long amount;
    private String currency;
    private String customerEmail;
    private String customerName;
}
