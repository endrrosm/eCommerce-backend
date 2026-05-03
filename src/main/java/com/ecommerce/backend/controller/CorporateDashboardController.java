package com.ecommerce.backend.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.ecommerce.backend.DTO.request.CorporateOrderStatusUpdateRequest;
import com.ecommerce.backend.DTO.response.CorporateDashboardResponse;
import com.ecommerce.backend.DTO.response.CorporateOrderResponse;
import com.ecommerce.backend.security.AuthenticatedUser;
import com.ecommerce.backend.service.CorporateDashboardService;
import com.ecommerce.backend.service.CorporateOrderService;

import java.util.List;

@RestController
@RequestMapping("/api/corporate")
@CrossOrigin(origins = "http://localhost:4200")
public class CorporateDashboardController {
    private final CorporateDashboardService corporateDashboardService;
    private final CorporateOrderService corporateOrderService;

    public CorporateDashboardController(
        CorporateDashboardService corporateDashboardService,
        CorporateOrderService corporateOrderService
    ) {
        this.corporateDashboardService = corporateDashboardService;
        this.corporateOrderService = corporateOrderService;
    }

    @GetMapping("/dashboard")
    public ResponseEntity<CorporateDashboardResponse> getDashboard(
        @RequestParam Long userId,
        @RequestParam(required = false, defaultValue = "30_DAYS") String range,
        @AuthenticationPrincipal AuthenticatedUser authenticatedUser
    ) {
        if (authenticatedUser == null || !userId.equals(authenticatedUser.userId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You can only access your own dashboard.");
        }

        return ResponseEntity.ok(corporateDashboardService.buildDashboard(userId, range));
    }

    @GetMapping("/orders")
    public ResponseEntity<List<CorporateOrderResponse>> getRecentOrders(
        @RequestParam Long userId,
        @AuthenticationPrincipal AuthenticatedUser authenticatedUser
    ) {
        validateSameUser(userId, authenticatedUser);
        return ResponseEntity.ok(corporateOrderService.getRecentOrders(userId));
    }

    @PatchMapping("/orders/{orderId}/status")
    public ResponseEntity<CorporateOrderResponse> updateOrderStatus(
        @PathVariable Long orderId,
        @RequestParam Long userId,
        @RequestBody CorporateOrderStatusUpdateRequest request,
        @AuthenticationPrincipal AuthenticatedUser authenticatedUser
    ) {
        validateSameUser(userId, authenticatedUser);
        return ResponseEntity.ok(corporateOrderService.updateOrderStatus(userId, orderId, request.getStatus()));
    }

    private void validateSameUser(Long requestedUserId, AuthenticatedUser authenticatedUser) {
        if (authenticatedUser == null || requestedUserId == null || !requestedUserId.equals(authenticatedUser.userId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You can only access your own dashboard.");
        }
    }
}
