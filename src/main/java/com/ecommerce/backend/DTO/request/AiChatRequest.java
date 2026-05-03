package com.ecommerce.backend.DTO.request;

public class AiChatRequest {
    private String query;
    private Long userId;

    public String getQuery() {
        return query;
    }

    public void setQuery(String query) {
        this.query = query;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }
}
