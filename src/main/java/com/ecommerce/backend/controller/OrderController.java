package com.ecommerce.backend.controller;

import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ecommerce.backend.DTO.request.OrderRequest;
import com.ecommerce.backend.DTO.response.OrderResponse;
import com.ecommerce.backend.Entity.Order;
import com.ecommerce.backend.security.AuthenticatedUser;
import com.ecommerce.backend.service.OrderService;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;


@RestController
@RequestMapping("/api/orders")
@CrossOrigin(origins = "http://localhost:4200", allowCredentials = "true")
public class OrderController {

    @Autowired
    private OrderService orderService;

    @GetMapping("/user/{userId}")
    public ResponseEntity<List<OrderResponse>> getUserOrders(
        @PathVariable Long userId,
        @AuthenticationPrincipal AuthenticatedUser authenticatedUser
    ) {
        validateSameUser(userId, authenticatedUser);
        return ResponseEntity.ok(orderService.getUserOrderResponses(userId));
    }

    @PostMapping
    public ResponseEntity<Order> placeOrder(
        @RequestBody OrderRequest request,
        @AuthenticationPrincipal AuthenticatedUser authenticatedUser
    ) {
        validateSameUser(request.getUserId(), authenticatedUser);
        Order newOrder = orderService.createOrder(request);
        return ResponseEntity.ok(newOrder);
    }

    private void validateSameUser(Long requestedUserId, AuthenticatedUser authenticatedUser) {
        if (authenticatedUser == null || requestedUserId == null || !requestedUserId.equals(authenticatedUser.userId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You can only access your own orders.");
        }
    }
}
