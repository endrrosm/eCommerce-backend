package com.ecommerce.backend.service;

import com.ecommerce.backend.Entity.User;

public record AiAccessScope(
    User user,
    boolean corporateUser,
    String scopeCode,
    String scopeSummary
) {
}
