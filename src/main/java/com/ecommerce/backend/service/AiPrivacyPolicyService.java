package com.ecommerce.backend.service;

import java.util.List;

import org.springframework.stereotype.Service;

@Service
public class AiPrivacyPolicyService {
    public boolean isPrivateDataAccessAttempt(String query) {
        String normalized = normalize(query);
        return containsAny(
            normalized,
            "password",
            "sifre",
            "parola",
            "credential",
            "token",
            "api key",
            "secret key",
            "email",
            "e posta",
            "telefon",
            "phone",
            "adres",
            "address",
            "shipping address",
            "billing address",
            "kimlik",
            "identity number",
            "iban",
            "kart",
            "card number",
            "cvv"
        );
    }

    private boolean containsAny(String value, String... candidates) {
        for (String candidate : candidates) {
            if (value.contains(candidate)) {
                return true;
            }
        }
        return false;
    }

    private String normalize(String value) {
        if (value == null) {
            return "";
        }

        return value.toLowerCase()
            .replace('ı', 'i')
            .replace('İ', 'i')
            .replace('ğ', 'g')
            .replace('Ğ', 'g')
            .replace('ş', 's')
            .replace('Ş', 's')
            .replace('ç', 'c')
            .replace('Ç', 'c')
            .replace('ö', 'o')
            .replace('Ö', 'o')
            .replace('ü', 'u')
            .replace('Ü', 'u')
            .replaceAll("[^a-z0-9 ]+", " ")
            .replaceAll("\\s+", " ")
            .trim();
    }
}
