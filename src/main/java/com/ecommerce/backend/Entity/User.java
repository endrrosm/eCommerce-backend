package com.ecommerce.backend.Entity;

import com.ecommerce.backend.enums.UserRoleType;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@Entity
@Table(name = "users")
public class User {
    
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long userId;

    @Column(name = "first_name")
    private String firstName;

    @Column(name = "last_name")
    private String LastName;
    
    @Column(name="email", unique = true)
    private String email;
    
    @Column(name = "password_hash")
    private String passwordHash; 

    @Column(name = "role_type")
    @Enumerated(EnumType.STRING)
    private UserRoleType roleType; 

}
