package com.ecommerce.backend.controller;

import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ecommerce.backend.DTO.request.AdminProductRequest;
import com.ecommerce.backend.DTO.request.AdminStoreRequest;
import com.ecommerce.backend.DTO.response.AdminProductResponse;
import com.ecommerce.backend.DTO.response.AdminStoreResponse;
import com.ecommerce.backend.security.AuthenticatedUser;
import com.ecommerce.backend.service.AdminManagementService;

@RestController
@RequestMapping("/api/admin")
@CrossOrigin(origins = "http://localhost:4200")
public class AdminManagementController {
    private final AdminManagementService adminManagementService;

    public AdminManagementController(AdminManagementService adminManagementService) {
        this.adminManagementService = adminManagementService;
    }

    @GetMapping("/products")
    public ResponseEntity<List<AdminProductResponse>> getProducts(
        @AuthenticationPrincipal AuthenticatedUser authenticatedUser
    ) {
        return ResponseEntity.ok(adminManagementService.getAllProducts(authenticatedUser));
    }

    @PostMapping("/products")
    public ResponseEntity<AdminProductResponse> createProduct(
        @AuthenticationPrincipal AuthenticatedUser authenticatedUser,
        @RequestBody AdminProductRequest request
    ) {
        return ResponseEntity.ok(adminManagementService.createProduct(authenticatedUser, request));
    }

    @PutMapping("/products/{productId}")
    public ResponseEntity<AdminProductResponse> updateProduct(
        @AuthenticationPrincipal AuthenticatedUser authenticatedUser,
        @PathVariable Long productId,
        @RequestBody AdminProductRequest request
    ) {
        return ResponseEntity.ok(adminManagementService.updateProduct(authenticatedUser, productId, request));
    }

    @DeleteMapping("/products/{productId}")
    public ResponseEntity<Void> deleteProduct(
        @AuthenticationPrincipal AuthenticatedUser authenticatedUser,
        @PathVariable Long productId
    ) {
        adminManagementService.deleteProduct(authenticatedUser, productId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/stores")
    public ResponseEntity<List<AdminStoreResponse>> getStores(
        @AuthenticationPrincipal AuthenticatedUser authenticatedUser
    ) {
        return ResponseEntity.ok(adminManagementService.getAllStores(authenticatedUser));
    }

    @PostMapping("/stores")
    public ResponseEntity<AdminStoreResponse> createStore(
        @AuthenticationPrincipal AuthenticatedUser authenticatedUser,
        @RequestBody AdminStoreRequest request
    ) {
        return ResponseEntity.ok(adminManagementService.createStore(authenticatedUser, request));
    }

    @PutMapping("/stores/{storeId}")
    public ResponseEntity<AdminStoreResponse> updateStore(
        @AuthenticationPrincipal AuthenticatedUser authenticatedUser,
        @PathVariable Long storeId,
        @RequestBody AdminStoreRequest request
    ) {
        return ResponseEntity.ok(adminManagementService.updateStore(authenticatedUser, storeId, request));
    }

    @DeleteMapping("/stores/{storeId}")
    public ResponseEntity<Void> deleteStore(
        @AuthenticationPrincipal AuthenticatedUser authenticatedUser,
        @PathVariable Long storeId
    ) {
        adminManagementService.deleteStore(authenticatedUser, storeId);
        return ResponseEntity.noContent().build();
    }
}
