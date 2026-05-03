package com.ecommerce.backend.service;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.ecommerce.backend.DTO.response.CorporateOrderResponse;
import com.ecommerce.backend.Entity.Order;
import com.ecommerce.backend.Entity.OrderItem;
import com.ecommerce.backend.Entity.Store;
import com.ecommerce.backend.Entity.User;
import com.ecommerce.backend.Product;
import com.ecommerce.backend.enums.OrderPaymentStatus;
import com.ecommerce.backend.enums.OrderStatus;
import com.ecommerce.backend.repository.OrderRepository;
import com.ecommerce.backend.repository.ProductRepository;
import com.ecommerce.backend.repository.StoreRepository;
import com.ecommerce.backend.repository.UserRepository;

@Service
public class CorporateOrderService {
    private static final int RECENT_ORDER_LIMIT = 25;

    private final OrderRepository orderRepository;
    private final ProductRepository productRepository;
    private final StoreRepository storeRepository;
    private final UserRepository userRepository;

    public CorporateOrderService(
        OrderRepository orderRepository,
        ProductRepository productRepository,
        StoreRepository storeRepository,
        UserRepository userRepository
    ) {
        this.orderRepository = orderRepository;
        this.productRepository = productRepository;
        this.storeRepository = storeRepository;
        this.userRepository = userRepository;
    }

    @Transactional(readOnly = true)
    public List<CorporateOrderResponse> getRecentOrders(Long ownerUserId) {
        Long storeId = resolveStoreId(ownerUserId);
        List<Order> orders = orderRepository.findDistinctByItemStoreIdOrderByCreatedAtDesc(storeId);
        Map<Long, Product> productsById = loadProducts(orders);

        return orders.stream()
            .limit(RECENT_ORDER_LIMIT)
            .map(order -> toResponse(order, storeId, productsById))
            .toList();
    }

    @Transactional
    public CorporateOrderResponse updateOrderStatus(Long ownerUserId, Long orderId, String rawStatus) {
        Long storeId = resolveStoreId(ownerUserId);
        Order order = orderRepository.findById(orderId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found."));

        if (!belongsToStore(order, storeId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You can only manage your own store orders.");
        }

        OrderStatus newStatus;
        try {
            newStatus = OrderStatus.from(rawStatus);
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid order status.");
        }

        applyStatusTransition(order, newStatus, storeId);
        Order savedOrder = orderRepository.save(order);
        Map<Long, Product> productsById = loadProducts(List.of(savedOrder));
        return toResponse(savedOrder, storeId, productsById);
    }

    private Long resolveStoreId(Long ownerUserId) {
        if (ownerUserId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Corporate user is required.");
        }

        return storeRepository.findByOwnerId(ownerUserId)
            .map(Store::getId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No store found for this corporate user."));
    }

    private Map<Long, Product> loadProducts(List<Order> orders) {
        return productRepository.findAllById(
            orders.stream()
                .flatMap(order -> safeItems(order).stream())
                .map(OrderItem::getProductId)
                .filter(Objects::nonNull)
                .distinct()
                .toList()
        ).stream().collect(Collectors.toMap(Product::getId, product -> product));
    }

    private CorporateOrderResponse toResponse(Order order, Long storeId, Map<Long, Product> productsById) {
        User customer = order.getUserId() == null ? null : userRepository.findById(order.getUserId()).orElse(null);
        List<OrderItem> storeItems = safeItems(order).stream()
            .filter(item -> Objects.equals(item.getStoreId(), storeId))
            .toList();

        int itemCount = storeItems.stream()
            .map(OrderItem::getQuantity)
            .filter(Objects::nonNull)
            .mapToInt(Integer::intValue)
            .sum();

        String itemSummary = storeItems.stream()
            .limit(3)
            .map(item -> {
                Product product = productsById.get(item.getProductId());
                String productName = product != null && product.getName() != null && !product.getName().isBlank()
                    ? product.getName()
                    : "Product #" + item.getProductId();
                int quantity = item.getQuantity() == null ? 0 : item.getQuantity();
                return productName + " x" + quantity;
            })
            .collect(Collectors.joining(", "));

        if (storeItems.size() > 3) {
            itemSummary = itemSummary + ", +" + (storeItems.size() - 3) + " more";
        }

        return new CorporateOrderResponse(
            order.getId(),
            order.getOrderNumber(),
            resolveCustomerName(customer, order),
            resolveCustomerEmail(customer),
            firstNonBlank(order.getShippingCity(), "-"),
            order.getStatusEnum() == null ? "PENDING" : order.getStatusEnum().name(),
            order.getGrandTotal(),
            firstNonBlank(order.getCurrency(), "USD"),
            order.getCreatedAt(),
            itemCount,
            itemSummary.isBlank() ? "No item details" : itemSummary
        );
    }

    private boolean belongsToStore(Order order, Long storeId) {
        return safeItems(order).stream().anyMatch(item -> Objects.equals(item.getStoreId(), storeId));
    }

    private void applyStatusTransition(Order order, OrderStatus newStatus, Long storeId) {
        LocalDateTime now = LocalDateTime.now();
        OrderStatus previousStatus = order.getStatusEnum();
        order.setStatus(newStatus);

        switch (newStatus) {
            case PENDING -> {
                order.setShippedAt(null);
                order.setDeliveredAt(null);
                order.setCancelledAt(null);
            }
            case PROCESSING -> {
                order.setDeliveredAt(null);
                order.setCancelledAt(null);
            }
            case SHIPPED -> {
                if (order.getShippedAt() == null) {
                    order.setShippedAt(now);
                }
                order.setDeliveredAt(null);
                order.setCancelledAt(null);
            }
            case DELIVERED -> {
                if (order.getShippedAt() == null) {
                    order.setShippedAt(now);
                }
                order.setDeliveredAt(now);
                order.setCancelledAt(null);
            }
            case CANCELLED -> {
                if (!OrderStatus.CANCELLED.equals(previousStatus)) {
                    restockOrderItems(order, storeId);
                }
                order.setCancelledAt(now);
                order.setDeliveredAt(null);

                if (order.getPaymentStatus() == OrderPaymentStatus.PAID
                    || order.getPaymentStatus() == OrderPaymentStatus.CAPTURED
                    || order.getPaymentStatus() == OrderPaymentStatus.AUTHORIZED) {
                    order.setPaymentStatus(OrderPaymentStatus.REFUNDED);
                    order.setNotes(appendRefundNote(order.getNotes(), now));
                }
            }
        }
    }

    private void restockOrderItems(Order order, Long storeId) {
        List<OrderItem> storeItems = safeItems(order).stream()
            .filter(item -> Objects.equals(item.getStoreId(), storeId))
            .toList();
        if (storeItems.isEmpty()) {
            return;
        }

        Map<Long, Product> productsById = productRepository.findAllById(
            storeItems.stream()
                .map(OrderItem::getProductId)
                .filter(Objects::nonNull)
                .distinct()
                .toList()
        ).stream().collect(Collectors.toMap(Product::getId, product -> product));

        for (OrderItem item : storeItems) {
            Product product = productsById.get(item.getProductId());
            if (product == null) {
                continue;
            }

            int currentStock = product.getStockQuantity() == null ? 0 : product.getStockQuantity();
            int restoreQuantity = item.getQuantity() == null ? 0 : item.getQuantity();
            product.setStockQuantity(currentStock + restoreQuantity);
        }

        productRepository.saveAll(productsById.values());
    }

    private String appendRefundNote(String existingNotes, LocalDateTime refundedAt) {
        String refundNote = "Refund processed on " + refundedAt + ". Customer was informed in order history.";
        if (existingNotes == null || existingNotes.isBlank()) {
            return refundNote;
        }

        if (existingNotes.contains(refundNote)) {
            return existingNotes;
        }

        return existingNotes + " | " + refundNote;
    }

    private List<OrderItem> safeItems(Order order) {
        return order.getItems() == null ? List.of() : order.getItems();
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return "";
    }

    private String resolveCustomerName(User user, Order order) {
        if (user != null) {
            String fullName = firstNonBlank(user.getFirstName(), "") + " " + firstNonBlank(user.getLastName(), "");
            String normalized = fullName.trim();
            if (!normalized.isBlank()) {
                return normalized;
            }
            if (user.getEmail() != null && !user.getEmail().isBlank()) {
                return user.getEmail().trim();
            }
        }

        if (order.getUserId() != null) {
            return "User #" + order.getUserId();
        }
        return "Unknown Customer";
    }

    private String resolveCustomerEmail(User user) {
        if (user != null && user.getEmail() != null && !user.getEmail().isBlank()) {
            return user.getEmail().trim();
        }
        return "unknown@example.com";
    }
}
