package com.ecommerce.backend.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.ecommerce.backend.Entity.User;

public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByEmail(String email);

    @Query(value = "select membership_type from customer_profiles where user_id = :userId limit 1", nativeQuery = true)
    Optional<String> findMembershipTypeByUserId(@Param("userId") Long userId);

}
