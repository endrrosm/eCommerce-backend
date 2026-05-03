package com.ecommerce.backend.enums;

import java.util.Locale;

public enum UserRoleType {
    ADMIN,
    INDIVIDUAL,
    SELLER,
    CORPORATE,
    CORPORATE_USER,
    BUSINESS,
    B2B;

    public static UserRoleType from(String value) {
        return value == null ? null : valueOf(normalize(value));
    }

    private static String normalize(String value) {
        return value.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
    }
}
