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

import com.ecommerce.backend.DTO.request.CorporateCatalogProductRequest;
import com.ecommerce.backend.DTO.response.CorporateCatalogProductResponse;
import com.ecommerce.backend.security.AuthenticatedUser;
import com.ecommerce.backend.service.CorporateCatalogService;

@RestController
@RequestMapping("/api/corporate/catalog")
@CrossOrigin(origins = "http://localhost:4200")
public class CorporateCatalogController {
    private final CorporateCatalogService corporateCatalogService;

    public CorporateCatalogController(CorporateCatalogService corporateCatalogService) {
        this.corporateCatalogService = corporateCatalogService;
    }

    @GetMapping
    public ResponseEntity<List<CorporateCatalogProductResponse>> getCatalog(
        @AuthenticationPrincipal AuthenticatedUser authenticatedUser
    ) {
        return ResponseEntity.ok(corporateCatalogService.getCatalogForOwner(authenticatedUser.userId()));
    }

    @PostMapping
    public ResponseEntity<CorporateCatalogProductResponse> createProduct(
        @AuthenticationPrincipal AuthenticatedUser authenticatedUser,
        @RequestBody CorporateCatalogProductRequest request
    ) {
        return ResponseEntity.ok(corporateCatalogService.createProduct(authenticatedUser.userId(), request));
    }

    @PutMapping("/{productId}")
    public ResponseEntity<CorporateCatalogProductResponse> updateProduct(
        @AuthenticationPrincipal AuthenticatedUser authenticatedUser,
        @PathVariable Long productId,
        @RequestBody CorporateCatalogProductRequest request
    ) {
        return ResponseEntity.ok(corporateCatalogService.updateProduct(authenticatedUser.userId(), productId, request));
    }

    @DeleteMapping("/{productId}")
    public ResponseEntity<Void> deleteProduct(
        @AuthenticationPrincipal AuthenticatedUser authenticatedUser,
        @PathVariable Long productId
    ) {
        corporateCatalogService.deleteProduct(authenticatedUser.userId(), productId);
        return ResponseEntity.noContent().build();
    }
}
