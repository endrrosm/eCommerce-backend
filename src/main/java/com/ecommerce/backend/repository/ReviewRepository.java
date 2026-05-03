package com.ecommerce.backend.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import com.ecommerce.backend.Entity.Review;
import com.ecommerce.backend.ReviewWithProduct;
import com.ecommerce.backend.ReviewWithUser;

@Repository
public interface ReviewRepository extends JpaRepository<Review, Long> {
    @Query(value = "SELECT r.id as id, r.star_rating as starRating, r.comment as comment, " +
                   "r.created_at as createdAt, u.first_name as firstName, u.last_name as lastName, " +
                   "CASE WHEN EXISTS (" +
                   "    SELECT 1 FROM order_items oi " +
                   "    JOIN orders o ON oi.order_id = o.id " +
                   "    WHERE oi.product_id = r.product_id AND o.user_id = r.user_id" +
                   ") THEN TRUE ELSE FALSE END as purchased " +
                   "FROM reviews r " +
                   "JOIN users u ON r.user_id = u.id " +
                   "WHERE r.product_id = :productId " +
                   "ORDER BY r.created_at DESC", nativeQuery = true)
    List<ReviewWithUser> findReviewsWithUserDetails(Long productId);

    @Query(value = "SELECT r.id as id, r.product_id as productId, p.name as productName, " +
                   "p.image_url as productImageUrl, r.star_rating as starRating, " +
                   "r.comment as comment, r.created_at as createdAt, " +
                   "CASE WHEN EXISTS (" +
                   "    SELECT 1 FROM order_items oi " +
                   "    JOIN orders o ON oi.order_id = o.id " +
                   "    WHERE oi.product_id = r.product_id AND o.user_id = r.user_id" +
                   ") THEN TRUE ELSE FALSE END as purchased " +
                   "FROM reviews r " +
                   "JOIN products p ON r.product_id = p.id " +
                   "WHERE r.user_id = :userId " +
                   "ORDER BY r.created_at DESC", nativeQuery = true)
    List<ReviewWithProduct> findReviewsByUserIdWithProductDetails(Long userId);

    List<Review> findByProductIdOrderByCreatedAtDesc(Long productId);
    List<Review> findByProductIdInOrderByCreatedAtDesc(List<Long> productIds);
    Optional<Review> findByUserIdAndProductId(Long userId, Long productId);
}
