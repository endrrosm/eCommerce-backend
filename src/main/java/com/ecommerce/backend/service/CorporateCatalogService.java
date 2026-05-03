package com.ecommerce.backend.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.ecommerce.backend.DTO.request.CorporateCatalogProductRequest;
import com.ecommerce.backend.DTO.response.CorporateCatalogProductResponse;
import com.ecommerce.backend.Entity.Category;
import com.ecommerce.backend.Entity.Store;
import com.ecommerce.backend.Product;
import com.ecommerce.backend.repository.CategoryRepository;
import com.ecommerce.backend.repository.ProductRepository;
import com.ecommerce.backend.repository.StoreRepository;

@Service
public class CorporateCatalogService {
    private final ProductRepository productRepository;
    private final CategoryRepository categoryRepository;
    private final StoreRepository storeRepository;

    public CorporateCatalogService(
        ProductRepository productRepository,
        CategoryRepository categoryRepository,
        StoreRepository storeRepository
    ) {
        this.productRepository = productRepository;
        this.categoryRepository = categoryRepository;
        this.storeRepository = storeRepository;
    }

    @Transactional(readOnly = true)
    public List<CorporateCatalogProductResponse> getCatalogForOwner(Long ownerId) {
        Long storeId = resolveStoreId(ownerId);
        return productRepository.findByStoreId(storeId).stream()
            .sorted(Comparator.comparing(Product::getUpdatedAt, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(Product::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
            .map(this::toResponse)
            .toList();
    }

    @Transactional
    public CorporateCatalogProductResponse createProduct(Long ownerId, CorporateCatalogProductRequest request) {
        Long storeId = resolveStoreId(ownerId);
        Category category = loadCategory(request.getCategoryId());
        validateRequest(request, null);

        Product product = new Product();
        product.setStoreId(storeId);
        applyRequest(product, request, category);

        return toResponse(productRepository.save(product));
    }

    @Transactional
    public CorporateCatalogProductResponse updateProduct(Long ownerId, Long productId, CorporateCatalogProductRequest request) {
        Long storeId = resolveStoreId(ownerId);
        Product product = productRepository.findById(productId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found."));

        if (!storeId.equals(product.getStoreId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You can only manage your own catalog.");
        }

        Category category = loadCategory(request.getCategoryId());
        validateRequest(request, productId);
        applyRequest(product, request, category);

        return toResponse(productRepository.save(product));
    }

    @Transactional
    public void deleteProduct(Long ownerId, Long productId) {
        Long storeId = resolveStoreId(ownerId);
        Product product = productRepository.findById(productId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found."));

        if (!storeId.equals(product.getStoreId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You can only manage your own catalog.");
        }

        productRepository.delete(product);
    }

    private void applyRequest(Product product, CorporateCatalogProductRequest request, Category category) {
        product.setCategoryId(category.getId());
        product.setSku(request.getSku().trim());
        product.setName(request.getName().trim());
        product.setSlug(generateUniqueSlug(request.getName(), product.getId()));
        product.setShortDescription(trimToNull(request.getShortDescription()));
        product.setBrand(trimToNull(request.getBrand()));
        product.setPrice(request.getPrice().setScale(2, RoundingMode.HALF_UP));
        product.setStockQuantity(request.getStockQuantity());
        product.setLowStockThreshold(request.getLowStockThreshold());
        product.setCurrency(normalizeCurrency(request.getCurrency()));
        product.setIsActive(Boolean.TRUE.equals(request.getIsActive()));
        product.setImageUrl(trimToNull(request.getImageUrl()));
        product.setAverageRating(product.getAverageRating() == null ? BigDecimal.ZERO : product.getAverageRating());
        product.setReviewCount(product.getReviewCount() == null ? 0 : product.getReviewCount());
        product.setUpdatedAt(LocalDateTime.now());
    }

    private void validateRequest(CorporateCatalogProductRequest request, Long productId) {
        if (request.getCategoryId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Category is required.");
        }
        if (request.getSku() == null || request.getSku().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "SKU is required.");
        }
        if (request.getName() == null || request.getName().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Product name is required.");
        }
        if (request.getPrice() == null || request.getPrice().compareTo(BigDecimal.ZERO) < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Price must be zero or greater.");
        }
        if (request.getStockQuantity() == null || request.getStockQuantity() < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Stock quantity must be zero or greater.");
        }
        if (request.getLowStockThreshold() == null || request.getLowStockThreshold() < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Low stock threshold must be zero or greater.");
        }

        String normalizedSlug = slugify(request.getName());
        boolean slugExists = productId == null
            ? productRepository.existsBySlug(normalizedSlug)
            : productRepository.existsBySlugAndIdNot(normalizedSlug, productId);
        if (slugExists) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A product with a similar slug already exists.");
        }
    }

    private Category loadCategory(Long categoryId) {
        return categoryRepository.findById(categoryId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Selected category does not exist."));
    }

    private Long resolveStoreId(Long ownerId) {
        return storeRepository.findByOwnerId(ownerId)
            .map(Store::getId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "No store is linked to this account."));
    }

    private CorporateCatalogProductResponse toResponse(Product product) {
        String categoryName = categoryRepository.findById(product.getCategoryId())
            .map(Category::getName)
            .orElse("Uncategorized");

        return new CorporateCatalogProductResponse(
            product.getId(),
            product.getCategoryId(),
            categoryName,
            product.getSku(),
            product.getSlug(),
            product.getName(),
            product.getShortDescription(),
            product.getBrand(),
            product.getPrice(),
            product.getStockQuantity(),
            product.getLowStockThreshold(),
            product.getCurrency(),
            product.getIsActive(),
            product.getImageUrl()
        );
    }

    private String generateUniqueSlug(String name, Long productId) {
        String baseSlug = slugify(name);
        String slug = baseSlug;
        int index = 2;

        while (productId == null
            ? productRepository.existsBySlug(slug)
            : productRepository.existsBySlugAndIdNot(slug, productId)) {
            slug = baseSlug + "-" + index++;
        }

        return slug;
    }

    private String slugify(String value) {
        String normalized = value == null ? "" : value.toLowerCase(Locale.ROOT).trim();
        normalized = normalized.replaceAll("[^a-z0-9]+", "-");
        normalized = normalized.replaceAll("^-+|-+$", "");
        return normalized.isBlank() ? "product" : normalized;
    }

    private String normalizeCurrency(String value) {
        return value == null || value.isBlank()
            ? "USD"
            : value.trim().toUpperCase(Locale.ROOT);
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }

        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
