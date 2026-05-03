package com.ecommerce.backend;

public class AiProductContext {
    private final String slug;
    private final String name;
    private final String brand;
    private final String shortDescription;
    private final String categoryName;
    private final Double price;
    private final Integer stockQuantity;
    private final Double averageRating;
    private final Integer reviewCount;
    private final String imageUrl;
    private final String currency;

    public AiProductContext(
        String slug,
        String name,
        String brand,
        String shortDescription,
        String categoryName,
        Double price,
        Integer stockQuantity,
        Double averageRating,
        Integer reviewCount,
        String imageUrl,
        String currency
    ) {
        this.slug = slug;
        this.name = name;
        this.brand = brand;
        this.shortDescription = shortDescription;
        this.categoryName = categoryName;
        this.price = price;
        this.stockQuantity = stockQuantity;
        this.averageRating = averageRating;
        this.reviewCount = reviewCount;
        this.imageUrl = imageUrl;
        this.currency = currency;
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

    public String getShortDescription() {
        return shortDescription;
    }

    public String getCategoryName() {
        return categoryName;
    }

    public Double getPrice() {
        return price;
    }

    public Integer getStockQuantity() {
        return stockQuantity;
    }

    public Double getAverageRating() {
        return averageRating;
    }

    public Integer getReviewCount() {
        return reviewCount;
    }

    public String getImageUrl() {
        return imageUrl;
    }

    public String getCurrency() {
        return currency;
    }
}
