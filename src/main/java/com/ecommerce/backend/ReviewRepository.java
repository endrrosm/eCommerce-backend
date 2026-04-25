package com.ecommerce.backend;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

@Repository
public interface ReviewRepository extends JpaRepository<Review, Long> {
    @Query(value = "SELECT r.id as id, r.star_rating as starRating, r.comment as comment, " +
                   "r.created_at as createdAt, u.first_name as firstName, u.last_name as lastName " +
                   "FROM reviews r " +
                   "JOIN users u ON r.user_id = u.id " +
                   "WHERE r.product_id = :productId " +
                   "ORDER BY r.created_at DESC", nativeQuery = true)
    List<ReviewWithUser> findReviewsWithUserDetails(Long productId);

    List<Review> findByProductIdOrderByCreatedAtDesc(Long productId);
}