package com.ecommerce.backend.security;

public record AuthenticatedUser(
    Long userId,
    String email,
    String roleType
) {
}
