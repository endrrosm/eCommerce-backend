package com.ecommerce.backend.Entity; 

import java.time.LocalDateTime;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonManagedReference;
import com.ecommerce.backend.enums.OrderPaymentStatus;
import com.ecommerce.backend.enums.OrderStatus;
import com.ecommerce.backend.enums.PaymentMethod;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import lombok.Data;

@Entity
@Table(name = "orders")
@Data 
public class Order {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "order_number")
    private String orderNumber;

    @Column(name = "user_id")
    private Long userId;

    @Enumerated(EnumType.STRING)
    private OrderStatus status;
    
    @Column(name = "payment_status")
    @Enumerated(EnumType.STRING)
    private OrderPaymentStatus paymentStatus;
    
    @Column(name = "payment_method")
    @Enumerated(EnumType.STRING)
    private PaymentMethod paymentMethod;

    @Transient
    private String customerName;

    @Transient
    private String customerEmail;

    @Transient
    private String customerPhone;

    // --- KARGO ADRESİ ---
    @Transient
    private String shippingFullName;

    @Column(name = "shipping_address_line1")
    private String shippingAddressLine1;

    @Transient
    private String shippingAddressLine2;

    @Column(name = "shipping_city")
    private String shippingCity;

    @Transient
    private String shippingState;

    @Transient
    private String shippingPostalCode;

    @Transient
    private String shippingCountry;

    // --- FATURA ADRESİ ---
    @Transient
    private String billingFullName;

    @Column(name = "billing_address_line1")
    private String billingAddressLine1;

    @Transient
    private String billingAddressLine2;

    @Column(name = "billing_city")
    private String billingCity;

    @Transient
    private String billingState;

    @Transient
    private String billingPostalCode;

    @Transient
    private String billingCountry;

    private String notes;

    // --- FİYATLANDIRMA ---
    @Column(name = "grand_total")
    private Double grandTotal;

    private String currency;

    @Transient
    private Double subtotalAmount;

    @Transient
    private Double discountAmount;

    @Transient
    private Double shippingAmount;

    @Transient
    private Double taxAmount;

    // --- TARİHLER ---
    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @Column(name = "paid_at")
    private LocalDateTime paidAt;

    @Column(name = "shipped_at")
    private LocalDateTime shippedAt;

    @Column(name = "delivered_at")
    private LocalDateTime deliveredAt;

    @Column(name = "cancelled_at")
    private LocalDateTime cancelledAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL)
    @JsonManagedReference 
    private List<OrderItem> items;

    @PrePersist
    protected void onCreate() {
        this.createdAt = LocalDateTime.now();
        this.updatedAt = LocalDateTime.now();
    }

    // Güncellendiğinde tarihi otomatik atar
    @PreUpdate
    protected void onUpdate() {
        this.updatedAt = LocalDateTime.now();
    }

    public OrderStatus getStatusEnum() {
        return status;
    }
}
