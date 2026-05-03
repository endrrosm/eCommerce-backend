package com.ecommerce.backend.service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.ecommerce.backend.DTO.request.OrderItemRequest;
import com.ecommerce.backend.DTO.request.OrderRequest;
import com.ecommerce.backend.DTO.response.OrderItemResponse;
import com.ecommerce.backend.DTO.response.OrderResponse;
import com.ecommerce.backend.Entity.Order;
import com.ecommerce.backend.Entity.OrderItem;
import com.ecommerce.backend.Entity.Store;
import com.ecommerce.backend.Product;
import com.ecommerce.backend.enums.OrderPaymentStatus;
import com.ecommerce.backend.enums.OrderStatus;
import com.ecommerce.backend.enums.PaymentMethod;
import com.ecommerce.backend.repository.OrderRepository;
import com.ecommerce.backend.repository.ProductRepository;
import com.ecommerce.backend.repository.StoreRepository;

@Service
public class OrderService {
    private static final DateTimeFormatter ORDER_DATE_FORMAT =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final OrderRepository orderRepository;
    private final ProductRepository productRepository;
    private final StoreRepository storeRepository;

    public OrderService(
        OrderRepository orderRepository,
        ProductRepository productRepository,
        StoreRepository storeRepository
    ) {
        this.orderRepository = orderRepository;
        this.productRepository = productRepository;
        this.storeRepository = storeRepository;
    }

    @Transactional
    public Order createOrder(OrderRequest request) {
        Order order = new Order();

        order.setOrderNumber("ORD-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        order.setUserId(request.getUserId());
        order.setPaymentMethod(resolvePaymentMethod(request.getPaymentMethod(), PaymentMethod.STRIPE));
        order.setPaymentStatus(resolvePaymentStatus(request.getPaymentStatus(), OrderPaymentStatus.PENDING));
        order.setCustomerName(request.getShippingFullName());
        order.setCustomerEmail(resolveText(request.getCustomerEmail(), "customer@test.com"));
        order.setCustomerPhone("555-000-0000");
        order.setStatus(OrderStatus.PENDING);
        order.setGrandTotal(request.getGrandTotal());
        order.setCurrency(request.getCurrency());
        order.setShippingFullName(request.getShippingFullName());
        order.setShippingCity(request.getShippingCity());
        order.setShippingAddressLine1(request.getShippingAddressLine1());
        order.setBillingFullName(request.getShippingFullName());
        order.setBillingCity(request.getShippingCity());
        order.setBillingAddressLine1(request.getShippingAddressLine1());
        order.setNotes(request.getNotes());

        if (OrderPaymentStatus.PAID.equals(order.getPaymentStatus())) {
            order.setPaidAt(LocalDateTime.now());
        }

        List<OrderItemRequest> requestedItems = request.getItems() == null ? List.of() : request.getItems();
        if (requestedItems.isEmpty()) {
            throw new IllegalArgumentException("Orders must include at least one item.");
        }

        Map<Long, Product> productsById = productRepository.findAllById(
            requestedItems.stream()
                .map(OrderItemRequest::getProductId)
                .filter(Objects::nonNull)
                .distinct()
                .toList()
        ).stream().collect(LinkedHashMap::new, (map, product) -> map.put(product.getId(), product), Map::putAll);

        List<OrderItem> items = new ArrayList<>();
        for (OrderItemRequest itemReq : requestedItems) {
            Product product = productsById.get(itemReq.getProductId());
            if (itemReq.getProductId() == null || product == null) {
                throw new IllegalArgumentException("Each order item must reference an existing product.");
            }
            int requestedQuantity = itemReq.getQuantity() == null ? 0 : itemReq.getQuantity();
            int availableStock = product.getStockQuantity() == null ? 0 : product.getStockQuantity();
            if (requestedQuantity <= 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Order item quantity must be greater than zero.");
            }
            if (requestedQuantity > availableStock) {
                throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "%s icin stok yetersiz. Stokta %d adet var.".formatted(
                        resolveProductName(product, itemReq.getProductId()),
                        availableStock
                    )
                );
            }

            OrderItem item = new OrderItem();
            item.setProductId(itemReq.getProductId());
            item.setStoreId(product.getStoreId());
            item.setQuantity(requestedQuantity);
            item.setPrice(itemReq.getUnitPrice());
            item.setUnitPrice(itemReq.getUnitPrice());
            item.setLineTotal(itemReq.getLineTotal());
            item.setOrder(order);
            items.add(item);

            product.setStockQuantity(availableStock - requestedQuantity);
        }

        productRepository.saveAll(productsById.values());
        order.setItems(items);
        return orderRepository.save(order);
    }

    @Transactional(readOnly = true)
    public String buildOrderContext(Long userId, String query) {
        OrderQueryCriteria criteria = OrderQueryCriteria.from(query);
        Specification<Order> specification = buildSpecification(userId, criteria);
        List<Order> orders = orderRepository.findAll(specification, buildSort(criteria));

        StringBuilder sb = new StringBuilder();
        sb.append("Order query interpretation:\n");
        sb.append("- Requested scope: ").append(criteria.describe()).append("\n");
        sb.append("- Results are sorted by ").append(criteria.sortDescription()).append(".\n");

        Map<Long, Product> productsById = loadProductsForOrders(orders);
        Map<Long, Store> storesById = loadStoresForOrders(orders, productsById);
        Store requestedStore = resolveRequestedStore(query, storesById);
        if (requestedStore != null) {
            Map<Long, Product> initialProductsById = productsById;
            orders = orders.stream()
                .filter(order -> orderContainsStore(order, requestedStore.getId(), initialProductsById))
                .toList();
            sb.append("- Requested store filter: ").append(requestedStore.getName())
                .append(" (Store ID: ").append(requestedStore.getId()).append(")\n");
        }

        if (criteria.limit() != null && orders.size() > criteria.limit()) {
            orders = orders.subList(0, criteria.limit());
        }

        if (orders.isEmpty()) {
            sb.append("- Result count: 0\n");
            if (requestedStore != null) {
                sb.append("No orders matched this user's request filters for store ")
                    .append(requestedStore.getName())
                    .append(".");
            } else {
                sb.append("No orders matched this user's request filters.");
            }
            return sb.toString();
        }

        productsById = loadProductsForOrders(orders);
        storesById = loadStoresForOrders(orders, productsById);
        sb.append("- Result count: ").append(orders.size()).append("\n");

        Long requestedStoreId = requestedStore == null ? null : requestedStore.getId();
        appendStoreShoppingSummary(sb, orders, productsById, storesById, requestedStoreId);

        if (criteria.isLatestFocused() && criteria.isPurchaseProductQuestion()) {
            appendLatestProductInference(sb, orders.get(0), productsById, storesById, requestedStoreId);
        }

        for (int i = 0; i < orders.size(); i++) {
            Order order = orders.get(i);
            if (i == 0 && criteria.isLatestFocused()) {
                sb.append("Latest matching order:\n");
            }

            appendOrderSummary(sb, order, productsById, storesById, requestedStoreId);
            sb.append("---\n");
        }

        return sb.toString();
    }

    @Transactional(readOnly = true)
    public String buildOrderContext(Long userId) {
        return buildOrderContext(userId, null);
    }

    @Transactional(readOnly = true)
    public List<OrderResponse> getUserOrderResponses(Long userId) {
        List<Order> orders = orderRepository.findByUserIdOrderByCreatedAtDesc(userId);
        Map<Long, Product> productsById = loadProductsForOrders(orders);

        return orders.stream()
            .map(order -> new OrderResponse(
                order.getOrderNumber(),
                order.getCreatedAt(),
                order.getGrandTotal(),
                order.getStatusEnum() == null ? "unknown" : order.getStatusEnum().name(),
                order.getPaymentStatus() == null ? "unknown" : order.getPaymentStatus().name(),
                buildCustomerNotice(order),
                (order.getItems() == null ? List.<OrderItem>of() : order.getItems()).stream()
                    .map(item -> toOrderItemResponse(item, productsById.get(item.getProductId())))
                    .toList()
            ))
            .toList();
    }

    private void appendLatestProductInference(
        StringBuilder sb,
        Order latestOrder,
        Map<Long, Product> productsById,
        Map<Long, Store> storesById,
        Long requestedStoreId
    ) {
        sb.append("Latest purchased product inference:\n");
        sb.append("- Infer the user's latest bought product from the newest order by Created At.\n");
        sb.append("- Latest order Created At: ").append(formatDateTime(latestOrder.getCreatedAt())).append("\n");

        List<OrderItem> visibleItems = filterVisibleItems(latestOrder, requestedStoreId, productsById);
        if (visibleItems.isEmpty()) {
            sb.append("- The latest order has no item rows.\n");
            return;
        }

        sb.append("- Latest order total: ")
            .append(requestedStoreId == null ? latestOrder.getGrandTotal() : sumVisibleLineTotal(visibleItems))
            .append(" ")
            .append(safeText(latestOrder.getCurrency()))
            .append("\n");
        sb.append("- Products in the latest order:\n");
        for (OrderItem item : visibleItems) {
            Product product = productsById.get(item.getProductId());
            sb.append("  - ")
                .append(resolveProductName(product, item.getProductId()))
                .append(" | Store: ").append(resolveStoreName(item, product, storesById))
                .append(" | Quantity: ").append(item.getQuantity())
                .append(" | Unit Price: ").append(item.getUnitPrice())
                .append(" | Line Total: ").append(item.getLineTotal())
                .append("\n");
        }
    }

    private void appendOrderSummary(
        StringBuilder sb,
        Order order,
        Map<Long, Product> productsById,
        Map<Long, Store> storesById,
        Long requestedStoreId
    ) {
        List<OrderItem> visibleItems = filterVisibleItems(order, requestedStoreId, productsById);
        sb.append("Order Number: ").append(order.getOrderNumber()).append("\n");
        sb.append("Created At: ").append(formatDateTime(order.getCreatedAt())).append("\n");
        sb.append("Status: ").append(safeEnum(order.getStatusEnum())).append("\n");
        sb.append("Payment Status: ").append(safeEnum(order.getPaymentStatus())).append("\n");
        if (requestedStoreId == null) {
            sb.append("Grand Total: ").append(order.getGrandTotal()).append(" ")
                .append(safeText(order.getCurrency())).append("\n");
        } else {
            sb.append("Store Filtered Total: ")
                .append(sumVisibleLineTotal(visibleItems))
                .append(" ")
                .append(safeText(order.getCurrency()))
                .append("\n");
        }

        if (!visibleItems.isEmpty()) {
            sb.append("Items:\n");

            for (OrderItem item : visibleItems) {
                Product product = productsById.get(item.getProductId());
                sb.append("- ")
                    .append(resolveProductName(product, item.getProductId()))
                    .append(" | Store: ").append(resolveStoreName(item, product, storesById))
                    .append(" x")
                    .append(item.getQuantity())
                    .append(", Unit Price: ")
                    .append(item.getUnitPrice())
                    .append(", Line Total: ")
                    .append(item.getLineTotal())
                    .append("\n");
            }
        }
    }

    private Specification<Order> buildSpecification(Long userId, OrderQueryCriteria criteria) {
        Specification<Order> specification = Specification.where(hasUserId(userId));

        if (criteria.status() != null) {
            specification = specification.and(hasStatus(criteria.status()));
        }

        if (criteria.paymentStatus() != null) {
            specification = specification.and(hasPaymentStatus(criteria.paymentStatus()));
        }

        return specification;
    }

    private Specification<Order> hasUserId(Long userId) {
        return (root, query, cb) -> cb.equal(root.get("userId"), userId);
    }

    private Specification<Order> hasStatus(String status) {
        return (root, query, cb) -> cb.equal(cb.upper(root.get("status")), status);
    }

    private Specification<Order> hasPaymentStatus(String paymentStatus) {
        return (root, query, cb) -> cb.equal(cb.upper(root.get("paymentStatus")), paymentStatus);
    }

    private Sort buildSort(OrderQueryCriteria criteria) {
        return Sort.by(criteria.direction(), criteria.sortField());
    }

    private String formatDateTime(LocalDateTime dateTime) {
        if (dateTime == null) {
            return "unknown";
        }

        return dateTime.format(ORDER_DATE_FORMAT);
    }

    private String resolveText(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    private PaymentMethod resolvePaymentMethod(String value, PaymentMethod fallback) {
        return value == null || value.isBlank() ? fallback : PaymentMethod.from(value);
    }

    private OrderPaymentStatus resolvePaymentStatus(String value, OrderPaymentStatus fallback) {
        return value == null || value.isBlank() ? fallback : OrderPaymentStatus.from(value);
    }

    private String safeEnum(Enum<?> value) {
        return value == null ? "unknown" : value.name();
    }

    private String safeText(String value) {
        return value == null ? "unknown" : value;
    }

    private Map<Long, Product> loadProductsForOrders(List<Order> orders) {
        return productRepository.findAllById(
            orders.stream()
                .flatMap(order -> order.getItems() == null ? java.util.stream.Stream.<OrderItem>empty() : order.getItems().stream())
                .map(OrderItem::getProductId)
                .filter(Objects::nonNull)
                .distinct()
                .toList()
        ).stream().collect(Collectors.toMap(Product::getId, product -> product));
    }

    private Map<Long, Store> loadStoresForOrders(List<Order> orders, Map<Long, Product> productsById) {
        return storeRepository.findAllById(
            orders.stream()
                .flatMap(order -> order.getItems() == null ? java.util.stream.Stream.<OrderItem>empty() : order.getItems().stream())
                .map(item -> resolveStoreId(item, productsById.get(item.getProductId())))
                .filter(Objects::nonNull)
                .distinct()
                .toList()
        ).stream().collect(Collectors.toMap(Store::getId, store -> store));
    }

    private void appendStoreShoppingSummary(
        StringBuilder sb,
        List<Order> orders,
        Map<Long, Product> productsById,
        Map<Long, Store> storesById,
        Long requestedStoreId
    ) {
        Map<Long, StoreSpendAggregate> aggregatesByStoreId = new LinkedHashMap<>();

        for (Order order : orders) {
            for (OrderItem item : filterVisibleItems(order, requestedStoreId, productsById)) {
                Long storeId = resolveStoreId(item, productsById.get(item.getProductId()));
                if (storeId == null) {
                    continue;
                }

                StoreSpendAggregate existing = aggregatesByStoreId.get(storeId);
                if (existing == null) {
                    aggregatesByStoreId.put(
                        storeId,
                        new StoreSpendAggregate(
                            storeId,
                            resolveStoreName(item, productsById.get(item.getProductId()), storesById),
                            1,
                            item.getQuantity() == null ? 0 : item.getQuantity(),
                            item.getLineTotal() == null ? 0d : item.getLineTotal()
                        )
                    );
                    continue;
                }

                aggregatesByStoreId.put(
                    storeId,
                    new StoreSpendAggregate(
                        existing.storeId(),
                        existing.storeName(),
                        existing.itemRows() + 1,
                        existing.quantity() + (item.getQuantity() == null ? 0 : item.getQuantity()),
                        existing.totalSpend() + (item.getLineTotal() == null ? 0d : item.getLineTotal())
                    )
                );
            }
        }

        if (aggregatesByStoreId.isEmpty()) {
            sb.append("Store shopping summary:\n");
            sb.append("- No store matches could be derived from the user's order items.\n");
            return;
        }

        sb.append("Store shopping summary:\n");
        aggregatesByStoreId.values().stream()
            .sorted((left, right) -> {
                int bySpend = Double.compare(right.totalSpend(), left.totalSpend());
                if (bySpend != 0) {
                    return bySpend;
                }
                int byQuantity = Integer.compare(right.quantity(), left.quantity());
                if (byQuantity != 0) {
                    return byQuantity;
                }
                return left.storeName().compareToIgnoreCase(right.storeName());
            })
            .forEach(store -> sb.append("- Store: ")
                .append(store.storeName())
                .append(" | Store ID: ").append(store.storeId())
                .append(" | Item Rows: ").append(store.itemRows())
                .append(" | Quantity: ").append(store.quantity())
                .append(" | Total Spend: ").append(store.totalSpend())
                .append("\n"));
    }

    private OrderItemResponse toOrderItemResponse(OrderItem item, Product product) {
        return new OrderItemResponse(
            item.getProductId(),
            product == null ? null : product.getImageUrl(),
            resolveProductName(product, item.getProductId()),
            product == null ? null : product.getSku(),
            item.getQuantity(),
            item.getUnitPrice()
        );
    }

    private String resolveProductName(Product product, Long productId) {
        if (product != null && product.getName() != null && !product.getName().isBlank()) {
            return product.getName();
        }
        return "Product #" + (productId == null ? "unknown" : productId);
    }

    private Long resolveStoreId(OrderItem item, Product product) {
        if (item != null && item.getStoreId() != null) {
            return item.getStoreId();
        }
        return product == null ? null : product.getStoreId();
    }

    private String resolveStoreName(OrderItem item, Product product, Map<Long, Store> storesById) {
        Long storeId = resolveStoreId(item, product);
        if (storeId == null) {
            return "unknown store";
        }

        Store store = storesById.get(storeId);
        if (store != null && store.getName() != null && !store.getName().isBlank()) {
            return store.getName();
        }

        return "Store #" + storeId;
    }

    private Store resolveRequestedStore(String query, Map<Long, Store> storesById) {
        String normalizedQuery = normalizeSearchText(query);
        if (normalizedQuery.isBlank()) {
            return null;
        }

        return storesById.values().stream()
            .filter(store -> store.getName() != null && !store.getName().isBlank())
            .filter(store -> normalizedQuery.contains(normalizeSearchText(store.getName())))
            .findFirst()
            .orElse(null);
    }

    private boolean orderContainsStore(Order order, Long storeId, Map<Long, Product> productsById) {
        if (storeId == null || order.getItems() == null) {
            return false;
        }

        return order.getItems().stream()
            .anyMatch(item -> Objects.equals(resolveStoreId(item, productsById.get(item.getProductId())), storeId));
    }

    private List<OrderItem> filterVisibleItems(Order order, Long requestedStoreId, Map<Long, Product> productsById) {
        if (order.getItems() == null || order.getItems().isEmpty()) {
            return List.of();
        }

        if (requestedStoreId == null) {
            return order.getItems();
        }

        return order.getItems().stream()
            .filter(item -> Objects.equals(resolveStoreId(item, productsById.get(item.getProductId())), requestedStoreId))
            .toList();
    }

    private double sumVisibleLineTotal(List<OrderItem> items) {
        return items.stream()
            .map(OrderItem::getLineTotal)
            .filter(Objects::nonNull)
            .mapToDouble(Double::doubleValue)
            .sum();
    }

    private String normalizeSearchText(String value) {
        if (value == null) {
            return "";
        }

        return java.text.Normalizer.normalize(value, java.text.Normalizer.Form.NFD)
            .replaceAll("\\p{M}+", "")
            .toLowerCase(Locale.ROOT)
            .replaceAll("[^a-z0-9 ]+", " ")
            .replaceAll("\\s+", " ")
            .trim();
    }

    private String buildCustomerNotice(Order order) {
        if (order.getStatusEnum() == null) {
            return null;
        }

        if (OrderStatus.CANCELLED.equals(order.getStatusEnum())) {
            if (OrderPaymentStatus.REFUNDED.equals(order.getPaymentStatus())) {
                return "Siparisiniz iptal edildi. Odemeniz iade edildi.";
            }

            return "Siparisiniz iptal edildi.";
        }

        return null;
    }

    private record OrderQueryCriteria(
        String status,
        String paymentStatus,
        String sortField,
        Sort.Direction direction,
        Integer limit,
        String describe,
        boolean purchaseProductQuestion
    ) {
        static OrderQueryCriteria from(String query) {
            String normalized = query == null ? "" : query.toLowerCase(Locale.ROOT);

            String status = null;
            if (containsAny(normalized, "pending", "beklemede")) {
                status = "PENDING";
            } else if (containsAny(normalized, "processing", "hazirlaniyor", "preparing")) {
                status = "PROCESSING";
            } else if (containsAny(normalized, "shipped", "kargoda", "in transit")) {
                status = "SHIPPED";
            } else if (containsAny(normalized, "delivered", "teslim", "arrived")) {
                status = "DELIVERED";
            } else if (containsAny(normalized, "cancelled", "canceled", "iptal")) {
                status = "CANCELLED";
            }

            String paymentStatus = null;
            if (containsAny(normalized, "paid", "odenmis", "ödenmiş")) {
                paymentStatus = "PAID";
            } else if (containsAny(normalized, "unpaid", "pending payment", "odenmemis", "ödenmemiş")) {
                paymentStatus = "PENDING";
            }

            boolean purchaseProductQuestion = containsAny(
                normalized,
                "last bought product",
                "latest bought product",
                "last purchased product",
                "latest purchased product",
                "most recently bought product",
                "most recently purchased product",
                "what did i buy last",
                "show me last bought product",
                "show me my last bought product",
                "son aldigim urun",
                "son aldığım ürün",
                "en son aldigim urun",
                "en son aldığım ürün",
                "son satin aldigim urun",
                "son satın aldığım ürün"
            );

            String sortField = "createdAt";
            Sort.Direction direction = Sort.Direction.DESC;
            Integer limit = null;
            String description = "all user orders";

            if (containsAny(normalized, "last order", "latest order", "most recent order", "son siparis", "son sipariş")
                || purchaseProductQuestion) {
                sortField = "createdAt";
                direction = Sort.Direction.DESC;
                limit = 1;
                description = purchaseProductQuestion ? "latest purchased product from latest order" : "latest order";
            } else if (containsAny(normalized, "first order", "oldest order", "ilk siparis", "ilk sipariş", "en eski")) {
                sortField = "createdAt";
                direction = Sort.Direction.ASC;
                limit = 1;
                description = "oldest order";
            } else if (containsAny(normalized, "highest price", "most expensive", "largest order", "en yuksek", "en yüksek", "en pahali", "en pahalı")) {
                sortField = "grandTotal";
                direction = Sort.Direction.DESC;
                limit = 3;
                description = "highest-value orders";
            } else if (containsAny(normalized, "lowest price", "cheapest", "smallest order", "en dusuk", "en düşük", "en ucuz")) {
                sortField = "grandTotal";
                direction = Sort.Direction.ASC;
                limit = 3;
                description = "lowest-value orders";
            } else if (status != null) {
                description = status.toLowerCase(Locale.ROOT) + " orders";
            }

            return new OrderQueryCriteria(
                status,
                paymentStatus,
                sortField,
                direction,
                limit,
                description,
                purchaseProductQuestion
            );
        }

        boolean isLatestFocused() {
            return "createdAt".equals(sortField) && direction == Sort.Direction.DESC && Integer.valueOf(1).equals(limit);
        }

        boolean isPurchaseProductQuestion() {
            return purchaseProductQuestion;
        }

        String sortDescription() {
            return sortField + " " + direction.name();
        }

        private static boolean containsAny(String value, String... candidates) {
            for (String candidate : candidates) {
                if (value.contains(candidate)) {
                    return true;
                }
            }
            return false;
        }
    }

    private record StoreSpendAggregate(
        Long storeId,
        String storeName,
        int itemRows,
        int quantity,
        double totalSpend
    ) {
    }
}
