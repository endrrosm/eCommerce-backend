package com.ecommerce.backend.enums;

import java.util.Locale;

public enum PaymentMethod {
    STRIPE,
    CARD,
    BANK_TRANSFER,
    CASH_ON_DELIVERY,
    WALLET;

    public static PaymentMethod from(String value) {
        return value == null ? null : valueOf(normalize(value));
    }

    private static String normalize(String value) {
        return value.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
    }
}
