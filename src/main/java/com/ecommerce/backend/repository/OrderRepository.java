package com.ecommerce.backend.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.ecommerce.backend.Entity.Order;

@Repository
public interface OrderRepository extends JpaRepository<Order, Long>, JpaSpecificationExecutor<Order> {
    List<Order> findByUserIdOrderByCreatedAtDesc(Long userId);
    List<Order> findByUserId(Long userId);

    @Query("""
        select distinct o
        from Order o
        join fetch o.items i
        where i.storeId = :storeId
        order by o.createdAt desc
        """)
    List<Order> findDistinctByItemStoreIdOrderByCreatedAtDesc(@Param("storeId") Long storeId);

    @Query("""
        select count(distinct o.id)
        from Order o
        join o.items i
        where i.storeId = :storeId
        """)
    long countDistinctByItemStoreId(@Param("storeId") Long storeId);

    @Query("""
        select (count(distinct o.id) > 0)
        from Order o
        join o.items i
        where i.storeId = :storeId
        """)
    boolean existsByItemStoreId(@Param("storeId") Long storeId);
}
