package com.ecommerce.backend.enums;

import java.util.Locale;

public enum ReviewSentiment {
    POSITIVE,
    NEGATIVE,
    NEUTRAL;

    public static ReviewSentiment from(String value) {
        return value == null ? null : valueOf(normalize(value));
    }

    private static String normalize(String value) {
        return value.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
    }
}
