package com.ecommerce.backend.DTO.response;

public record AdminStoreResponse(
    Long id,
    Long ownerId,
    String ownerEmail,
    String ownerName,
    String name,
    Integer productCount
) {}
