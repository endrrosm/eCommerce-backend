package com.ecommerce.backend.DTO.response;

import java.util.List;

public class AiChatResponse {
    private final String answer;
    private final boolean blocked;
    private final String reason;
    private final List<AiProductCardResponse> products;
    private final String scope;
    private final String scopeSummary;

    public AiChatResponse(
        String answer,
        boolean blocked,
        String reason,
        List<AiProductCardResponse> products,
        String scope,
        String scopeSummary
    ) {
        this.answer = answer;
        this.blocked = blocked;
        this.reason = reason;
        this.products = products;
        this.scope = scope;
        this.scopeSummary = scopeSummary;
    }

    public String getAnswer() {
        return answer;
    }

    public boolean isBlocked() {
        return blocked;
    }

    public String getReason() {
        return reason;
    }

    public List<AiProductCardResponse> getProducts() {
        return products;
    }

    public String getScope() {
        return scope;
    }

    public String getScopeSummary() {
        return scopeSummary;
    }
}
