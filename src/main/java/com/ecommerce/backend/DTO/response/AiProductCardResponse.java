package com.ecommerce.backend.DTO.response;

public class AiProductCardResponse {
    private final String slug;
    private final String name;
    private final String brand;
    private final String categoryName;
    private final String shortDescription;
    private final Double price;
    private final String currency;
    private final String imageUrl;
    private final Double averageRating;
    private final Integer reviewCount;
    private final Integer stockQuantity;

    public AiProductCardResponse(
        String slug,
        String name,
        String brand,
        String categoryName,
        String shortDescription,
        Double price,
        String currency,
        String imageUrl,
        Double averageRating,
        Integer reviewCount,
        Integer stockQuantity
    ) {
        this.slug = slug;
        this.name = name;
        this.brand = brand;
        this.categoryName = categoryName;
        this.shortDescription = shortDescription;
        this.price = price;
        this.currency = currency;
        this.imageUrl = imageUrl;
        this.averageRating = averageRating;
        this.reviewCount = reviewCount;
        this.stockQuantity = stockQuantity;
    }

    public String getSlug() {
        return slug;
    }

    public String getName() {
        return name;
    }

    public String getBrand() {
        return brand;
    }

    public String getCategoryName() {
        return categoryName;
    }

    public String getShortDescription() {
        return shortDescription;
    }

    public Double getPrice() {
        return price;
    }

    public String getCurrency() {
        return currency;
    }

    public String getImageUrl() {
        return imageUrl;
    }

    public Double getAverageRating() {
        return averageRating;
    }

    public Integer getReviewCount() {
        return reviewCount;
    }

    public Integer getStockQuantity() {
        return stockQuantity;
    }
}
