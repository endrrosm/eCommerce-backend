package com.ecommerce.backend.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import com.ecommerce.backend.Product;

@Repository
public interface ProductRepository extends JpaRepository<Product, Long> {
    Optional<Product> findBySlug(String slug);
    boolean existsBySlug(String slug);
    boolean existsBySlugAndIdNot(String slug, Long id);
    List<Product> findByStoreId(Long storeId);
    boolean existsByStoreId(Long storeId);
    void deleteByStoreId(Long storeId);

    Page<Product> findByCategoryId(Long categoryId, Pageable pageable);

    Page<Product> findByCategoryIdIn(Iterable<Long> categoryIds, Pageable pageable);

    Page<Product> findByNameContainingIgnoreCase(String name, Pageable pageable);

    Page<Product> findByCategoryIdAndNameContainingIgnoreCase(Long categoryId, String name, Pageable pageable);

    Page<Product> findByCategoryIdInAndNameContainingIgnoreCase(
        Iterable<Long> categoryIds,
        String name,
        Pageable pageable
    );

    Page<Product> findByNameContainingIgnoreCaseOrShortDescriptionContainingIgnoreCase(
        String name,
        String shortDescription,
        Pageable pageable
    );
}
