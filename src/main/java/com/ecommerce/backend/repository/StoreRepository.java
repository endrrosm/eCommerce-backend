package com.ecommerce.backend.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import com.ecommerce.backend.Entity.Store;

@Repository
public interface StoreRepository extends JpaRepository<Store, Long> {
    Optional<Store> findByOwnerId(Long ownerId);
    Optional<Store> findTopByOrderByIdDesc();
    boolean existsByOwnerId(Long ownerId);
    boolean existsByOwnerIdAndIdNot(Long ownerId, Long id);
}
