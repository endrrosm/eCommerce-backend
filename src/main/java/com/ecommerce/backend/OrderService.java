package com.ecommerce.backend;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;


@Service
public class OrderService {

    private final OrderRepository orderRepository;

    public OrderService(OrderRepository orderRepository) {
        this.orderRepository = orderRepository;
    }

    @Transactional
    public Order createOrder(OrderRequest request) {
        Order order = new Order();
        
        order.setOrderNumber("ORD-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        order.setUserId(request.getUserId());
        
        // YENİ EKLENEN KISIM: Veritabanı NULL kızmasın diye varsayılan değerler
        order.setStoreId(1L); // Varsayılan mağaza ID'si
        order.setPaymentMethod("CREDIT_CARD"); 
        order.setPaymentStatus("PAID"); 
        order.setCustomerName(request.getShippingFullName()); // Formdan gelen ismi buraya da kopyaladık
        order.setCustomerEmail("customer@test.com"); // Şimdilik varsayılan email
        order.setCustomerPhone("555-000-0000"); // Şimdilik varsayılan telefon
        
        // Önceki alanlar (Buralar aynı kalacak)
        order.setStatus("PENDING"); 
        order.setGrandTotal(request.getGrandTotal());
        order.setCurrency(request.getCurrency());
        order.setShippingFullName(request.getShippingFullName());
        order.setShippingCity(request.getShippingCity());
        order.setShippingAddressLine1(request.getShippingAddressLine1());
        // createdAt ve updatedAt @PrePersist tarafından otomatik eklenecek

        List<OrderItem> items = new ArrayList<>();
        for (OrderItemRequest itemReq : request.getItems()) {
            OrderItem item = new OrderItem();
            item.setProductId(itemReq.getProductId());
            item.setProductSku(itemReq.getProductSku());
            item.setProductName(itemReq.getProductName());
            item.setProductImageUrl(itemReq.getProductImageUrl());
            item.setQuantity(itemReq.getQuantity());
            
            // YENİ EKLENEN KISIM: Senin tablon hem price hem unit_price istiyordu
            item.setPrice(itemReq.getUnitPrice());
            item.setUnitPrice(itemReq.getUnitPrice());
            item.setLineTotal(itemReq.getLineTotal());
            
            item.setOrder(order); 
            items.add(item);
        }
        
        order.setItems(items);
        return orderRepository.save(order); 
    }
}