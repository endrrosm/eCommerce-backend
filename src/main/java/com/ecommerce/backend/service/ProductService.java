package com.ecommerce.backend.service; 

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.math.BigDecimal;
import java.math.RoundingMode;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.ecommerce.backend.Entity.Review;
import com.ecommerce.backend.Entity.User;
import com.ecommerce.backend.Entity.Category;
import com.ecommerce.backend.Product;
import com.ecommerce.backend.DTO.request.ProductReviewRequest;
import com.ecommerce.backend.enums.ReviewSentiment;
import com.ecommerce.backend.enums.UserRoleType;
import com.ecommerce.backend.repository.CategoryRepository;
import com.ecommerce.backend.repository.ProductRepository;
import com.ecommerce.backend.repository.ReviewRepository;
import com.ecommerce.backend.repository.UserRepository;

@Service
public class ProductService {

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private CategoryRepository categoryRepository;

    @Autowired
    private ReviewRepository reviewRepository;

    @Autowired
    private UserRepository userRepository;

    public Page<Product> getAllProducts(Long categoryId, String searchTerm, int page, int size, String sortParam) {
        
        Sort sort = Sort.unsorted();

        if (sortParam != null && !sortParam.equals("default") && sortParam.contains(",")) {
            String[] sortSplit = sortParam.split(",");
            if (sortSplit.length == 2) {
                String sortBy = sortSplit[0];       
                String sortDirection = sortSplit[1];

                if (sortDirection.equalsIgnoreCase("asc")) {
                    sort = Sort.by(sortBy).ascending();
                } else {
                    sort = Sort.by(sortBy).descending();
                }
            }
        }

        Pageable pageable = PageRequest.of(page, size, sort);
        List<Long> categoryIds = resolveCategoryTreeIds(categoryId);

        if (!categoryIds.isEmpty() && searchTerm != null && !searchTerm.trim().isEmpty()) {
            return productRepository.findByCategoryIdInAndNameContainingIgnoreCase(categoryIds, searchTerm.trim(), pageable);
        }
        if (searchTerm != null && !searchTerm.trim().isEmpty()) {
            return productRepository.findByNameContainingIgnoreCase(searchTerm.trim(), pageable);
        }
        if (!categoryIds.isEmpty()) {
            return productRepository.findByCategoryIdIn(categoryIds, pageable);
        }

        return productRepository.findAll(pageable);
    }

    @Transactional
    public void submitReview(Long productId, Long userId, ProductReviewRequest request) {
        if (userId == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "You must be logged in to leave a review.");
        }
        if (request.getStarRating() == null || request.getStarRating() < 1 || request.getStarRating() > 5) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Star rating must be between 1 and 5.");
        }

        Product product = productRepository.findById(productId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found."));
        User user = userRepository.findById(userId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found."));

        if (user.getRoleType() == UserRoleType.ADMIN
            || user.getRoleType() == UserRoleType.CORPORATE
            || user.getRoleType() == UserRoleType.CORPORATE_USER
            || user.getRoleType() == UserRoleType.SELLER
            || user.getRoleType() == UserRoleType.BUSINESS
            || user.getRoleType() == UserRoleType.B2B) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "This account cannot leave product reviews.");
        }

        Review review = reviewRepository.findByUserIdAndProductId(userId, productId)
            .orElseGet(Review::new);
        review.setUserId(userId);
        review.setProductId(productId);
        review.setStarRating(request.getStarRating());
        review.setComment(normalizeComment(request.getComment()));
        review.setSentiment(resolveSentiment(request.getStarRating()));
        reviewRepository.save(review);

        updateProductReviewMetrics(product);
    }

    private List<Long> resolveCategoryTreeIds(Long categoryId) {
        if (categoryId == null) {
            return List.of();
        }

        List<Category> categories = categoryRepository.findAll();
        Map<Long, List<Long>> childrenByParent = new HashMap<>();

        for (Category category : categories) {
            if (category.getParentId() != null) {
                childrenByParent
                    .computeIfAbsent(category.getParentId(), key -> new ArrayList<>())
                    .add(category.getId());
            }
        }

        List<Long> resolvedIds = new ArrayList<>();
        ArrayDeque<Long> queue = new ArrayDeque<>();
        queue.add(categoryId);

        while (!queue.isEmpty()) {
            Long currentId = queue.removeFirst();
            if (resolvedIds.contains(currentId)) {
                continue;
            }

            resolvedIds.add(currentId);
            for (Long childId : childrenByParent.getOrDefault(currentId, List.of())) {
                queue.addLast(childId);
            }
        }

        return resolvedIds;
    }

    private void updateProductReviewMetrics(Product product) {
        List<Review> reviews = reviewRepository.findByProductIdOrderByCreatedAtDesc(product.getId());
        int reviewCount = reviews.size();
        BigDecimal averageRating = reviews.stream()
            .map(Review::getStarRating)
            .filter(rating -> rating != null)
            .map(BigDecimal::valueOf)
            .min(Comparator.naturalOrder())
            .orElse(BigDecimal.ZERO);

        if (reviewCount > 0) {
            int total = reviews.stream()
                .map(Review::getStarRating)
                .filter(rating -> rating != null)
                .mapToInt(Integer::intValue)
                .sum();
            averageRating = BigDecimal.valueOf(total)
                .divide(BigDecimal.valueOf(reviewCount), 2, RoundingMode.HALF_UP);
        }

        product.setReviewCount(reviewCount);
        product.setAverageRating(averageRating);
        productRepository.save(product);
    }

    private ReviewSentiment resolveSentiment(int starRating) {
        if (starRating >= 4) {
            return ReviewSentiment.POSITIVE;
        }
        if (starRating <= 2) {
            return ReviewSentiment.NEGATIVE;
        }
        return ReviewSentiment.NEUTRAL;
    }

    private String normalizeComment(String comment) {
        if (comment == null) {
            return null;
        }

        String trimmed = comment.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
