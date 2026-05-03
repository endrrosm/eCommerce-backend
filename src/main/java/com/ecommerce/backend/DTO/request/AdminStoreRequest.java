package com.ecommerce.backend.DTO.request;

import lombok.Data;

@Data
public class AdminStoreRequest {
    private Long ownerId;
    private String name;
}
