package com.ecommerce.backend.service;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.ecommerce.backend.DTO.request.PaymentIntentRequest;
import com.ecommerce.backend.DTO.response.PaymentIntentResponse;

@Service
public class PaymentService {
    private static final String STRIPE_PAYMENT_INTENTS_URL = "https://api.stripe.com/v1/payment_intents";
    private static final Pattern ID_PATTERN = Pattern.compile("\"id\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern CLIENT_SECRET_PATTERN = Pattern.compile("\"client_secret\"\\s*:\\s*\"([^\"]+)\"");

    private final HttpClient httpClient;
    private final String stripeSecretKey;
    private final String stripePublishableKey;

    public PaymentService(
        @Value("${stripe.secret-key:}") String stripeSecretKey,
        @Value("${stripe.publishable-key:}") String stripePublishableKey
    ) {
        this.httpClient = HttpClient.newHttpClient();
        this.stripeSecretKey = stripeSecretKey;
        this.stripePublishableKey = stripePublishableKey;
    }

    public PaymentIntentResponse createPaymentIntent(PaymentIntentRequest request) {
        if (stripeSecretKey == null || stripeSecretKey.isBlank()) {
            throw new IllegalStateException("Stripe secret key is not configured.");
        }
        if (request.getAmount() == null || request.getAmount() <= 0) {
            throw new IllegalArgumentException("Payment amount must be greater than zero.");
        }

        try {
            HttpRequest httpRequest = HttpRequest.newBuilder()
                .uri(URI.create(STRIPE_PAYMENT_INTENTS_URL))
                .header("Authorization", "Bearer " + stripeSecretKey)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(buildStripeFormBody(request)))
                .build();

            HttpResponse<String> response = httpClient.send(httpRequest, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IllegalStateException("Stripe PaymentIntent creation failed: " + response.body());
            }

            String responseBody = response.body();
            return new PaymentIntentResponse(
                extractValue(responseBody, CLIENT_SECRET_PATTERN, "client_secret"),
                extractValue(responseBody, ID_PATTERN, "id")
            );
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Stripe request was interrupted.", ex);
        } catch (IOException ex) {
            throw new IllegalStateException("Stripe request failed.", ex);
        }
    }

    public String getPublishableKey() {
        if (stripePublishableKey == null || stripePublishableKey.isBlank()) {
            throw new IllegalStateException("Stripe publishable key is not configured.");
        }

        return stripePublishableKey;
    }

    private String buildStripeFormBody(PaymentIntentRequest request) {
        List<String> params = new ArrayList<>();
        params.add(encode("amount", String.valueOf(request.getAmount())));
        params.add(encode("currency", normalizeCurrency(request.getCurrency())));
        params.add(encode("payment_method_types[]", "card"));
        params.add(encode("metadata[customer_email]", defaultString(request.getCustomerEmail(), "unknown")));
        params.add(encode("metadata[customer_name]", defaultString(request.getCustomerName(), "unknown")));
        params.add(encode("metadata[source]", "ecommerce-checkout"));
        return String.join("&", params);
    }

    private String normalizeCurrency(String currency) {
        if (currency == null || currency.isBlank()) {
            return "usd";
        }

        return currency.toLowerCase();
    }

    private String defaultString(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    private String encode(String key, String value) {
        return URLEncoder.encode(key, StandardCharsets.UTF_8)
            + "="
            + URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private String extractValue(String body, Pattern pattern, String fieldName) {
        Matcher matcher = pattern.matcher(body);
        if (!matcher.find()) {
            throw new IllegalStateException("Stripe response did not contain " + fieldName + ".");
        }

        return matcher.group(1);
    }
}
