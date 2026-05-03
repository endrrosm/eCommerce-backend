package com.ecommerce.backend.service;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import com.ecommerce.backend.Entity.User;
import com.ecommerce.backend.enums.UserRoleType;
import com.ecommerce.backend.security.AuthenticatedUser;

@Service
public class AiAccessScopeService {
    private final UserService userService;

    public AiAccessScopeService(UserService userService) {
        this.userService = userService;
    }

    public AiAccessScope resolve(AuthenticatedUser authenticatedUser) {
        if (authenticatedUser == null || authenticatedUser.userId() == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Please log in to use the AI assistant.");
        }

        User user = userService.findById(authenticatedUser.userId());
        if (authenticatedUser.email() != null
            && !authenticatedUser.email().isBlank()
            && user.getEmail() != null
            && !authenticatedUser.email().equalsIgnoreCase(user.getEmail())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Authenticated account context is invalid.");
        }

        boolean corporateUser = isCorporateUser(user);
        String scopeCode = corporateUser ? "CORPORATE_OWN_STORE" : "INDIVIDUAL_SELF_SERVICE";
        String scopeSummary = corporateUser
            ? "Corporate scope: can access only data tied to the authenticated user's own store. This includes the store's own products/catalog, order items and related order rows where the item store_id matches the user's store, reviews written on the store's own products, and non-private attributes of the users who wrote those reviews."
            : "Individual scope: public product catalog and the authenticated user's own orders.";

        return new AiAccessScope(user, corporateUser, scopeCode, scopeSummary);
    }

    private boolean isCorporateUser(User user) {
        if (user == null || user.getRoleType() == null) {
            return false;
        }

        return switch (user.getRoleType()) {
            case SELLER, CORPORATE, CORPORATE_USER, BUSINESS, B2B -> true;
            default -> false;
        };
    }
}
