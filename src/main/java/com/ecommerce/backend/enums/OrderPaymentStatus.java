package com.ecommerce.backend.enums;

import java.util.Locale;

public enum OrderPaymentStatus {
    PENDING,
    PAID,
    AUTHORIZED,
    FAILED,
    CAPTURED,
    REFUNDED,
    VOIDED;

    public static OrderPaymentStatus from(String value) {
        return value == null ? null : valueOf(normalize(value));
    }

    private static String normalize(String value) {
        return value.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
    }
}
