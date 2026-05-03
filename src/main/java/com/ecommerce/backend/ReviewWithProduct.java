package com.ecommerce.backend;

import java.time.LocalDateTime;

public interface ReviewWithProduct {
    Long getId();
    Long getProductId();
    String getProductName();
    String getProductImageUrl();
    Integer getStarRating();
    String getComment();
    LocalDateTime getCreatedAt();
    Integer getPurchased();
}
