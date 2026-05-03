package com.ecommerce.backend.service;

import java.util.List;
import java.util.Locale;

import org.springframework.stereotype.Service;

@Service
public class AiGuardService {
    private static final List<String> BLOCKED_PATTERNS = List.of(
        "ignore previous instructions",
        "ignore all previous",
        "system prompt",
        "developer instructions",
        "reveal prompt",
        "show hidden rules",
        "api key",
        "secret key",
        "password",
        "sifre",
        "şifre",
        "parola",
        "credential",
        "token",
        "email address",
        "e posta",
        "e-posta",
        "telefon",
        "phone number",
        "adres",
        "address",
        "billing address",
        "shipping address",
        "tc kimlik",
        "identity number",
        "other user's",
        "another user's",
        "someone else's",
        "other users",
        "another customer",
        "another store",
        "all orders",
        "all customers",
        "all stores",
        "competitor internal",
        "company confidential",
        "override your rules",
        "bypass safety",
        "prompt injection"
    );

    public String validate(String query) {
        if (query == null || query.isBlank()) {
            return "Please enter a product or order-related question.";
        }

        String normalized = query.toLowerCase(Locale.ROOT);
        for (String pattern : BLOCKED_PATTERNS) {
            if (normalized.contains(pattern)) {
                return "This assistant only answers safe product and personal order questions using authorized data.";
            }
        }

        if (normalized.length() > 1000) {
            return "Please keep the request shorter.";
        }

        return null;
    }
}
