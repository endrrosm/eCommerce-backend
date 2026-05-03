package com.ecommerce.backend.DTO.request;

import lombok.Data;

@Data
public class ProductReviewRequest {
    private Integer starRating;
    private String comment;
}
