package com.ecommerce.backend;

import lombok.AllArgsConstructor;
import lombok.Data;

@Data
@AllArgsConstructor
public class StripeConfigResponse {
    private String publishableKey;
}
