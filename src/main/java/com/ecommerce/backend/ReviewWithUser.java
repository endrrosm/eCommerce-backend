package com.ecommerce.backend; // veya .dto

import java.time.LocalDateTime;

public interface ReviewWithUser {
    Long getId();
    Integer getStarRating();
    String getComment();
    LocalDateTime getCreatedAt();
    String getFirstName();
    String getLastName();
    Integer getPurchased();
}
