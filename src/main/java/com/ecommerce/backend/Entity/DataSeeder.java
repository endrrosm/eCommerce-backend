package com.ecommerce.backend.Entity;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;

import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.ecommerce.backend.enums.OrderStatus;
import com.ecommerce.backend.repository.OrderRepository;
import com.ecommerce.backend.repository.UserRepository;
import com.ecommerce.backend.enums.UserRoleType;

@Component
public class DataSeeder implements CommandLineRunner {

    private final UserRepository userRepository;
    private final OrderRepository orderRepository;

    public DataSeeder(UserRepository userRepository, OrderRepository orderRepository) {
        this.userRepository = userRepository;
        this.orderRepository = orderRepository;
    }

    @Override
    @Transactional
    public void run(String... args) throws Exception {
        User testUser = userRepository.findByEmail("ender@test.com").orElseGet(() -> {
            User newUser = new User();
            newUser.setFirstName("Ender");
            newUser.setLastName("Test");
            newUser.setEmail("ender@test.com");
            newUser.setRoleType(UserRoleType.INDIVIDUAL);
            newUser.setPasswordHash(sha256Hex("ender"));
            return userRepository.save(newUser);
        });

        if (!orderRepository.findByUserIdOrderByCreatedAtDesc(testUser.getUserId()).isEmpty()) {
            return;
        }

        List<Order> sourceOrders = orderRepository.findByUserIdOrderByCreatedAtDesc(2L);
        int copiedOrderCount = 0;

        for (Order sourceOrder : sourceOrders) {
            if (copiedOrderCount >= 5) {
                break;
            }

            Order clonedOrder = new Order();
            clonedOrder.setOrderNumber(sourceOrder.getOrderNumber() + "-TEST");
            clonedOrder.setUserId(testUser.getUserId());
            clonedOrder.setStatus(sourceOrder.getStatusEnum());
            clonedOrder.setPaymentStatus(sourceOrder.getPaymentStatus());
            clonedOrder.setPaymentMethod(sourceOrder.getPaymentMethod());
            clonedOrder.setCustomerName(testUser.getFirstName() + " " + testUser.getLastName());
            clonedOrder.setCustomerEmail(testUser.getEmail());
            clonedOrder.setCustomerPhone(sourceOrder.getCustomerPhone());
            clonedOrder.setShippingFullName(sourceOrder.getShippingFullName());
            clonedOrder.setShippingAddressLine1(sourceOrder.getShippingAddressLine1());
            clonedOrder.setShippingAddressLine2(sourceOrder.getShippingAddressLine2());
            clonedOrder.setShippingCity(sourceOrder.getShippingCity());
            clonedOrder.setShippingState(sourceOrder.getShippingState());
            clonedOrder.setShippingPostalCode(sourceOrder.getShippingPostalCode());
            clonedOrder.setShippingCountry(sourceOrder.getShippingCountry());
            clonedOrder.setBillingFullName(sourceOrder.getBillingFullName());
            clonedOrder.setBillingAddressLine1(sourceOrder.getBillingAddressLine1());
            clonedOrder.setBillingAddressLine2(sourceOrder.getBillingAddressLine2());
            clonedOrder.setBillingCity(sourceOrder.getBillingCity());
            clonedOrder.setBillingState(sourceOrder.getBillingState());
            clonedOrder.setBillingPostalCode(sourceOrder.getBillingPostalCode());
            clonedOrder.setBillingCountry(sourceOrder.getBillingCountry());
            clonedOrder.setNotes(sourceOrder.getNotes());
            clonedOrder.setGrandTotal(sourceOrder.getGrandTotal());
            clonedOrder.setCurrency(sourceOrder.getCurrency());
            clonedOrder.setSubtotalAmount(sourceOrder.getSubtotalAmount());
            clonedOrder.setDiscountAmount(sourceOrder.getDiscountAmount());
            clonedOrder.setShippingAmount(sourceOrder.getShippingAmount());
            clonedOrder.setTaxAmount(sourceOrder.getTaxAmount());
            clonedOrder.setPaidAt(sourceOrder.getPaidAt());
            clonedOrder.setShippedAt(sourceOrder.getShippedAt());
            clonedOrder.setDeliveredAt(sourceOrder.getDeliveredAt());
            clonedOrder.setCancelledAt(sourceOrder.getCancelledAt());

            List<OrderItem> clonedItems = new ArrayList<>();
            if (sourceOrder.getItems() != null) {
                for (OrderItem sourceItem : sourceOrder.getItems()) {
                    OrderItem clonedItem = new OrderItem();
                    clonedItem.setProductId(sourceItem.getProductId());
                    clonedItem.setStoreId(sourceItem.getStoreId());
                    clonedItem.setQuantity(sourceItem.getQuantity());
                    clonedItem.setPrice(sourceItem.getPrice());
                    clonedItem.setUnitPrice(sourceItem.getUnitPrice());
                    clonedItem.setLineTotal(sourceItem.getLineTotal());
                    clonedItem.setOrder(clonedOrder);
                    clonedItems.add(clonedItem);
                }
            }

            clonedOrder.setItems(clonedItems);
            orderRepository.save(clonedOrder);
            copiedOrderCount++;
        }
    }

    private String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();

            for (byte b : hash) {
                hex.append(String.format("%02x", b));
            }

            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 algorithm is not available", e);
        }
    }
}
