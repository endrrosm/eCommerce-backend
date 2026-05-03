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

import com.ecommerce.backend.DTO.request.AdminProductRequest;
import com.ecommerce.backend.DTO.request.AdminStoreRequest;
import com.ecommerce.backend.DTO.response.AdminProductResponse;
import com.ecommerce.backend.DTO.response.AdminStoreResponse;
import com.ecommerce.backend.Entity.Category;
import com.ecommerce.backend.Entity.Store;
import com.ecommerce.backend.Entity.User;
import com.ecommerce.backend.Product;
import com.ecommerce.backend.enums.UserRoleType;
import com.ecommerce.backend.repository.CategoryRepository;
import com.ecommerce.backend.repository.ProductRepository;
import com.ecommerce.backend.repository.StoreRepository;
import com.ecommerce.backend.repository.UserRepository;
import com.ecommerce.backend.security.AuthenticatedUser;

@Service
public class AdminManagementService {
    private final ProductRepository productRepository;
    private final StoreRepository storeRepository;
    private final CategoryRepository categoryRepository;
    private final UserRepository userRepository;

    public AdminManagementService(
        ProductRepository productRepository,
        StoreRepository storeRepository,
        CategoryRepository categoryRepository,
        UserRepository userRepository
    ) {
        this.productRepository = productRepository;
        this.storeRepository = storeRepository;
        this.categoryRepository = categoryRepository;
        this.userRepository = userRepository;
    }

    @Transactional(readOnly = true)
    public List<AdminProductResponse> getAllProducts(AuthenticatedUser authenticatedUser) {
        requireAdmin(authenticatedUser);

        return productRepository.findAll().stream()
            .sorted(Comparator.comparing(Product::getUpdatedAt, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(Product::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
            .map(this::toAdminProductResponse)
            .toList();
    }

    @Transactional
    public AdminProductResponse createProduct(AuthenticatedUser authenticatedUser, AdminProductRequest request) {
        requireAdmin(authenticatedUser);
        validateAdminProductRequest(request, null);

        Store store = loadStore(request.getStoreId());
        Category category = loadCategory(request.getCategoryId());

        Product product = new Product();
        product.setStoreId(store.getId());
        applyAdminProductRequest(product, request, category);

        return toAdminProductResponse(productRepository.save(product));
    }

    @Transactional
    public AdminProductResponse updateProduct(AuthenticatedUser authenticatedUser, Long productId, AdminProductRequest request) {
        requireAdmin(authenticatedUser);
        validateAdminProductRequest(request, productId);

        Product product = productRepository.findById(productId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found."));
        Store store = loadStore(request.getStoreId());
        Category category = loadCategory(request.getCategoryId());

        product.setStoreId(store.getId());
        applyAdminProductRequest(product, request, category);

        return toAdminProductResponse(productRepository.save(product));
    }

    @Transactional
    public void deleteProduct(AuthenticatedUser authenticatedUser, Long productId) {
        requireAdmin(authenticatedUser);

        Product product = productRepository.findById(productId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found."));
        productRepository.delete(product);
    }

    @Transactional(readOnly = true)
    public List<AdminStoreResponse> getAllStores(AuthenticatedUser authenticatedUser) {
        requireAdmin(authenticatedUser);

        return storeRepository.findAll().stream()
            .sorted(Comparator.comparing(Store::getId, Comparator.nullsLast(Comparator.naturalOrder())))
            .map(this::toAdminStoreResponse)
            .toList();
    }

    @Transactional
    public AdminStoreResponse createStore(AuthenticatedUser authenticatedUser, AdminStoreRequest request) {
        requireAdmin(authenticatedUser);
        validateStoreRequest(request, null);

        User owner = loadOwner(request.getOwnerId());
        Store store = new Store();
        store.setId(resolveNextStoreId());
        store.setOwnerId(owner.getUserId());
        store.setName(request.getName().trim());

        return toAdminStoreResponse(storeRepository.save(store));
    }

    @Transactional
    public AdminStoreResponse updateStore(AuthenticatedUser authenticatedUser, Long storeId, AdminStoreRequest request) {
        requireAdmin(authenticatedUser);
        validateStoreRequest(request, storeId);

        Store store = storeRepository.findById(storeId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Store not found."));
        User owner = loadOwner(request.getOwnerId());

        store.setOwnerId(owner.getUserId());
        store.setName(request.getName().trim());

        return toAdminStoreResponse(storeRepository.save(store));
    }

    @Transactional
    public void deleteStore(AuthenticatedUser authenticatedUser, Long storeId) {
        requireAdmin(authenticatedUser);

        Store store = storeRepository.findById(storeId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Store not found."));

        productRepository.deleteByStoreId(storeId);
        storeRepository.delete(store);
    }

    private void requireAdmin(AuthenticatedUser authenticatedUser) {
        if (authenticatedUser == null || authenticatedUser.roleType() == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication is required.");
        }

        UserRoleType role = UserRoleType.from(authenticatedUser.roleType());
        if (role != UserRoleType.ADMIN) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Admin access is required.");
        }
    }

    private void validateAdminProductRequest(AdminProductRequest request, Long productId) {
        if (request.getStoreId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Store is required.");
        }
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

    private void validateStoreRequest(AdminStoreRequest request, Long storeId) {
        if (request.getOwnerId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Owner id is required.");
        }
        if (request.getName() == null || request.getName().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Store name is required.");
        }

        boolean ownerAlreadyAssigned = storeId == null
            ? storeRepository.existsByOwnerId(request.getOwnerId())
            : storeRepository.existsByOwnerIdAndIdNot(request.getOwnerId(), storeId);
        if (ownerAlreadyAssigned) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "This owner already has a store.");
        }
    }

    private void applyAdminProductRequest(Product product, AdminProductRequest request, Category category) {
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

    private Store loadStore(Long storeId) {
        return storeRepository.findById(storeId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Selected store does not exist."));
    }

    private Category loadCategory(Long categoryId) {
        return categoryRepository.findById(categoryId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Selected category does not exist."));
    }

    private User loadOwner(Long ownerId) {
        User owner = userRepository.findById(ownerId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Selected owner does not exist."));

        if (owner.getRoleType() != null && owner.getRoleType() == UserRoleType.ADMIN) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Admin users cannot be assigned as store owners.");
        }

        return owner;
    }

    private Long resolveNextStoreId() {
        return storeRepository.findTopByOrderByIdDesc()
            .map(Store::getId)
            .map(id -> id + 1)
            .orElse(1L);
    }

    private AdminProductResponse toAdminProductResponse(Product product) {
        String categoryName = categoryRepository.findById(product.getCategoryId())
            .map(Category::getName)
            .orElse("Uncategorized");
        String storeName = storeRepository.findById(product.getStoreId())
            .map(Store::getName)
            .orElse("Unknown Store");

        return new AdminProductResponse(
            product.getId(),
            product.getStoreId(),
            storeName,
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

    private AdminStoreResponse toAdminStoreResponse(Store store) {
        User owner = store.getOwnerId() == null
            ? null
            : userRepository.findById(store.getOwnerId()).orElse(null);
        String ownerFirstName = owner == null || owner.getFirstName() == null ? "" : owner.getFirstName().trim();
        String ownerLastName = owner == null || owner.getLastName() == null ? "" : owner.getLastName().trim();
        String ownerName = (ownerFirstName + " " + ownerLastName).trim();

        return new AdminStoreResponse(
            store.getId(),
            store.getOwnerId(),
            owner == null ? null : owner.getEmail(),
            ownerName.isBlank() ? null : ownerName,
            store.getName(),
            productRepository.findByStoreId(store.getId()).size()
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
