package com.ecommerce.backend;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserRepository extends JpaRepository<User, Long> {
    Optional<User> findByEmail(String email);

    @Query("SELECT new com.ecommerce.dto.UserDTO(u.id, u.firstName, u.lastName, u.email, cp.membershipType) " +
           "FROM User u " +
           "JOIN CustomerProfile cp ON u.id = cp.userId " +
           "WHERE u.id = :id")
    Optional<UserDTO> findUserDetailsById(@Param("id") Long id);
}
