package com.ecommerce.backend.controller;

import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ecommerce.backend.DTO.request.ProductReviewRequest;
import com.ecommerce.backend.Product;
import com.ecommerce.backend.ReviewWithProduct;
import com.ecommerce.backend.ReviewWithUser;
import com.ecommerce.backend.repository.ProductRepository;
import com.ecommerce.backend.repository.ReviewRepository;
import com.ecommerce.backend.security.AuthenticatedUser;
import com.ecommerce.backend.service.ProductService;


@RestController
@RequestMapping("/api/products")
@CrossOrigin(origins = "http://localhost:4200")
public class ProductController {
    
    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private ReviewRepository reviewRepository;

    @Autowired
    private ProductService productService;

    @GetMapping("/{id}")
    public ResponseEntity<Product> getProductById(@PathVariable Long id) {
        return productRepository.findById(id)
                .map(product -> ResponseEntity.ok().body(product))
                .orElse(ResponseEntity.notFound().build());
    }

    @GetMapping("/slug/{slug}")
    public ResponseEntity<Product> getProductBySlug(@PathVariable String slug) {
        return productRepository.findBySlug(slug)
                .map(product -> ResponseEntity.ok().body(product))
                .orElse(ResponseEntity.notFound().build());
    }

    @GetMapping
    public ResponseEntity<Page<Product>> getAllProducts(
            @RequestParam(required = false) Long categoryId,
            @RequestParam(required = false) String searchTerm,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "40") int size,
            @RequestParam(required = false, defaultValue = "default") String sort) {
        
        Page<Product> products = productService.getAllProducts(categoryId, searchTerm, page, size, sort);
        
        return ResponseEntity.ok(products);
    }

    @GetMapping("/{productId}/reviews")
    public ResponseEntity<List<ReviewWithUser>> getProductReviews(@PathVariable Long productId) {
        List<ReviewWithUser> reviews = reviewRepository.findReviewsWithUserDetails(productId);
        return ResponseEntity.ok(reviews);
    }

    @GetMapping("/reviews/mine")
    public ResponseEntity<List<ReviewWithProduct>> getMyReviews(
        @AuthenticationPrincipal AuthenticatedUser authenticatedUser
    ) {
        if (authenticatedUser == null || authenticatedUser.userId() == null) {
            return ResponseEntity.status(401).build();
        }

        List<ReviewWithProduct> reviews = reviewRepository.findReviewsByUserIdWithProductDetails(authenticatedUser.userId());
        return ResponseEntity.ok(reviews);
    }

    @PostMapping("/{productId}/reviews")
    public ResponseEntity<Void> submitProductReview(
        @PathVariable Long productId,
        @AuthenticationPrincipal AuthenticatedUser authenticatedUser,
        @RequestBody ProductReviewRequest request
    ) {
        productService.submitReview(productId, authenticatedUser == null ? null : authenticatedUser.userId(), request);
        return ResponseEntity.ok().build();
    }
}
