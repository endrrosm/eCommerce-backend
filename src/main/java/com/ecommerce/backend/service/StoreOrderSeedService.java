package com.ecommerce.backend.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.SplittableRandom;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ecommerce.backend.Product;
import com.ecommerce.backend.Entity.Order;
import com.ecommerce.backend.Entity.OrderItem;
import com.ecommerce.backend.Entity.Store;
import com.ecommerce.backend.Entity.User;
import com.ecommerce.backend.enums.OrderPaymentStatus;
import com.ecommerce.backend.enums.OrderStatus;
import com.ecommerce.backend.enums.PaymentMethod;
import com.ecommerce.backend.enums.UserRoleType;
import com.ecommerce.backend.repository.OrderRepository;
import com.ecommerce.backend.repository.ProductRepository;
import com.ecommerce.backend.repository.StoreRepository;
import com.ecommerce.backend.repository.UserRepository;

@Service
public class StoreOrderSeedService {
    private static final String[] FIRST_NAMES = {
        "Liam", "Olivia", "Noah", "Emma", "Mason", "Ava", "Ethan", "Sofia", "Lucas", "Mila",
        "Elif", "Deniz", "Arda", "Zeynep", "Selin", "Can", "Mert", "Ada", "Ece", "Atlas"
    };
    private static final String[] LAST_NAMES = {
        "Smith", "Johnson", "Brown", "Taylor", "Anderson", "Thomas", "White", "Martin", "Hall", "Walker",
        "Yilmaz", "Kaya", "Demir", "Aydin", "Celik", "Sahin", "Kaplan", "Arslan"
    };
    private static final String[] CITIES = {
        "Istanbul", "Ankara", "Izmir", "London", "Madrid", "Berlin", "Amsterdam", "Paris", "Rome", "Vienna"
    };
    private static final String[] STATES = {
        "Istanbul", "Ankara", "Izmir", "England", "Community of Madrid", "Berlin", "North Holland", "Ile-de-France", "Lazio", "Vienna"
    };
    private static final String[] COUNTRIES = {
        "Turkey", "United Kingdom", "Spain", "Germany", "Netherlands", "France", "Italy", "Austria"
    };
    private static final String[] STREET_PREFIXES = {
        "Market", "Oak", "River", "Pine", "Sunset", "Liberty", "Maple", "Cedar", "Harbor", "Ataturk"
    };
    private static final String[] STREET_SUFFIXES = {
        "Street", "Avenue", "Boulevard", "Road", "Lane"
    };

    private final StoreRepository storeRepository;
    private final ProductRepository productRepository;
    private final OrderRepository orderRepository;
    private final UserRepository userRepository;

    public StoreOrderSeedService(
        StoreRepository storeRepository,
        ProductRepository productRepository,
        OrderRepository orderRepository,
        UserRepository userRepository
    ) {
        this.storeRepository = storeRepository;
        this.productRepository = productRepository;
        this.orderRepository = orderRepository;
        this.userRepository = userRepository;
    }

    @Transactional
    public SeedSummary seedStores(int minOrdersPerStore, int maxOrdersPerStore) {
        if (minOrdersPerStore < 1 || maxOrdersPerStore < minOrdersPerStore) {
            throw new IllegalArgumentException("Order seed limits are invalid.");
        }

        List<Store> stores = storeRepository.findAll().stream()
            .sorted(Comparator.comparing(Store::getId))
            .toList();
        List<Product> catalogTemplates = productRepository.findAll().stream()
            .filter(product -> Boolean.TRUE.equals(product.getIsActive()))
            .toList();

        List<User> customers = userRepository.findAll().stream()
            .filter(user -> user.getRoleType() != UserRoleType.CORPORATE)
            .toList();

        if (customers.isEmpty()) {
            throw new IllegalStateException("No shopper accounts were found for synthetic store orders.");
        }

        int storesUpdated = 0;
        int storesBootstrapped = 0;
        int storesSkipped = 0;
        long ordersCreated = 0;
        long itemRowsCreated = 0;

        for (Store store : stores) {
            List<Product> storeProducts = productRepository.findByStoreId(store.getId()).stream()
                .filter(product -> Boolean.TRUE.equals(product.getIsActive()))
                .filter(product -> safeInt(product.getStockQuantity()) > 0)
                .toList();

            if (storeProducts.isEmpty()) {
                storeProducts = productRepository.findByStoreId(store.getId());
            }

            if (storeProducts.isEmpty()) {
                storeProducts = createStarterCatalog(store, catalogTemplates);
                if (!storeProducts.isEmpty()) {
                    storesBootstrapped++;
                }
            }

            if (storeProducts.isEmpty()) {
                storesSkipped++;
                continue;
            }

            long existingCount = orderRepository.countDistinctByItemStoreId(store.getId());
            int targetOrderCount = deterministicTarget(store.getId(), minOrdersPerStore, maxOrdersPerStore);
            long missingCount = Math.max(0, targetOrderCount - existingCount);

            if (missingCount == 0) {
                continue;
            }

            List<Order> generatedOrders = generateOrders(
                store,
                storeProducts,
                customers,
                (int) missingCount,
                existingCount
            );

            orderRepository.saveAll(generatedOrders);
            storesUpdated++;
            ordersCreated += generatedOrders.size();
            itemRowsCreated += generatedOrders.stream().mapToLong(order -> order.getItems().size()).sum();
        }

        return new SeedSummary(stores.size(), storesUpdated, storesBootstrapped, storesSkipped, ordersCreated, itemRowsCreated);
    }

    @Transactional
    public OrderDateRedistributionSummary redistributeOrderDatesByRequestedBands() {
        List<Order> orders = orderRepository.findAll().stream()
            .sorted(Comparator.comparing(Order::getId))
            .toList();

        LocalDateTime now = LocalDateTime.now();
        LocalDateTime oldestBoundary = now.minusYears(9);
        int total = orders.size();
        int firstBandEnd = Math.min(total, (int) Math.round(total * 0.10d));
        int secondBandEnd = Math.min(total, (int) Math.round(total * 0.40d));
        int thirdBandEnd = Math.min(total, (int) Math.round(total * 0.70d));

        for (int i = 0; i < total; i++) {
            Order order = orders.get(i);
            SplittableRandom random = new SplittableRandom(orderSeed(order, i));
            LocalDateTime createdAt = switch (bandForIndex(i, firstBandEnd, secondBandEnd, thirdBandEnd)) {
                case 0 -> evenlyDistributedDate(now.minusDays(23), now, i, 0, firstBandEnd, random);
                case 1 -> evenlyDistributedDate(now.minusMonths(6), now.minusDays(23).minusSeconds(1), i, firstBandEnd, secondBandEnd, random);
                case 2 -> evenlyDistributedDate(now.minusYears(1), now.minusMonths(6).minusSeconds(1), i, secondBandEnd, thirdBandEnd, random);
                default -> evenlyDistributedDate(oldestBoundary, now.minusYears(1).minusSeconds(1), i, thirdBandEnd, total, random);
            };

            order.setCreatedAt(createdAt);
            applyLifecycleDates(order, createdAt, random, now);
        }

        orderRepository.saveAll(orders);
        return new OrderDateRedistributionSummary(
            orders.size(),
            oldestBoundary,
            now,
            firstBandEnd,
            secondBandEnd,
            thirdBandEnd
        );
    }

    private List<Order> generateOrders(
        Store store,
        List<Product> products,
        List<User> customers,
        int count,
        long existingCount
    ) {
        List<Order> orders = new ArrayList<>(count);
        LocalDateTime now = LocalDateTime.now();
        String currency = safe(products.getFirst().getCurrency()).isBlank() ? "USD" : products.getFirst().getCurrency();

        for (int i = 0; i < count; i++) {
            long sequence = existingCount + i + 1L;
            SplittableRandom random = new SplittableRandom(store.getId() * 1_000_003L + sequence * 97L);
            User customer = customers.get(random.nextInt(customers.size()));
            LocalDateTime createdAt = randomCreatedAt(random, now);
            OrderState state = randomState(random, createdAt);

            List<OrderItem> items = generateItems(random, products);
            double subtotal = items.stream().mapToDouble(item -> safeDouble(item.getLineTotal())).sum();
            double discount = random.nextInt(100) < 22 ? roundMoney(subtotal * random.nextDouble(0.03, 0.18)) : 0;
            double shipping = subtotal >= 150 ? 0 : roundMoney(random.nextDouble(4, 18));
            double tax = roundMoney((subtotal - discount) * random.nextDouble(0.05, 0.14));
            double grandTotal = roundMoney(subtotal - discount + shipping + tax);

            Order order = new Order();
            order.setOrderNumber(buildOrderNumber(store.getId(), sequence));
            order.setUserId(customer.getUserId());
            order.setStatus(state.status());
            order.setPaymentStatus(state.paymentStatus());
            order.setPaymentMethod(PaymentMethod.STRIPE);
            order.setCustomerName(truncate(fullName(customer, random), 120));
            order.setCustomerEmail(truncate(buildCustomerEmail(customer, random), 190));
            order.setCustomerPhone(truncate(buildPhone(random), 32));

            String shippingName = truncate(order.getCustomerName(), 120);
            String addressLine1 = truncate(buildStreet(random), 180);
            String addressLine2 = random.nextInt(100) < 35 ? truncate("Apartment " + random.nextInt(1, 25), 120) : null;
            String city = truncate(pick(random, CITIES), 80);
            String stateName = truncate(pick(random, STATES), 80);
            String postalCode = truncate(buildPostalCode(random), 24);
            String country = truncate(pick(random, COUNTRIES), 80);

            order.setShippingFullName(shippingName);
            order.setShippingAddressLine1(addressLine1);
            order.setShippingAddressLine2(addressLine2);
            order.setShippingCity(city);
            order.setShippingState(stateName);
            order.setShippingPostalCode(postalCode);
            order.setShippingCountry(country);

            order.setBillingFullName(shippingName);
            order.setBillingAddressLine1(addressLine1);
            order.setBillingAddressLine2(addressLine2);
            order.setBillingCity(city);
            order.setBillingState(stateName);
            order.setBillingPostalCode(postalCode);
            order.setBillingCountry(country);

            order.setNotes(random.nextInt(100) < 15 ? truncate("Seeded store order for analytics coverage.", 255) : null);
            order.setCurrency(currency);
            order.setSubtotalAmount(roundMoney(subtotal));
            order.setDiscountAmount(discount);
            order.setShippingAmount(shipping);
            order.setTaxAmount(tax);
            order.setGrandTotal(grandTotal);
            order.setCreatedAt(createdAt);
            order.setPaidAt(state.paidAt());
            order.setShippedAt(state.shippedAt());
            order.setDeliveredAt(state.deliveredAt());
            order.setCancelledAt(state.cancelledAt());
            order.setUpdatedAt(lastRelevantTimestamp(state, createdAt));

            for (OrderItem item : items) {
                item.setOrder(order);
            }
            order.setItems(items);
            orders.add(order);
        }

        return orders;
    }

    private void applyLifecycleDates(Order order, LocalDateTime createdAt, SplittableRandom random, LocalDateTime now) {
        OrderStatus status = order.getStatusEnum();
        OrderPaymentStatus paymentStatus = order.getPaymentStatus();

        LocalDateTime paidAt = null;
        LocalDateTime shippedAt = null;
        LocalDateTime deliveredAt = null;
        LocalDateTime cancelledAt = null;

        if (OrderPaymentStatus.PAID.equals(paymentStatus)
            || OrderStatus.PROCESSING.equals(status)
            || OrderStatus.SHIPPED.equals(status)
            || OrderStatus.DELIVERED.equals(status)) {
            paidAt = clampToNow(createdAt.plusHours(random.nextInt(1, 48)), now);
        }

        if (OrderStatus.SHIPPED.equals(status) || OrderStatus.DELIVERED.equals(status)) {
            LocalDateTime shipBase = paidAt != null ? paidAt : createdAt;
            shippedAt = clampToNow(shipBase.plusHours(random.nextInt(6, 120)), now);
        }

        if (OrderStatus.DELIVERED.equals(status)) {
            LocalDateTime deliveryBase = shippedAt != null ? shippedAt : (paidAt != null ? paidAt : createdAt);
            deliveredAt = clampToNow(deliveryBase.plusDays(random.nextInt(1, 12)), now);
        }

        if (OrderStatus.CANCELLED.equals(status)) {
            cancelledAt = clampToNow(createdAt.plusHours(random.nextInt(1, 72)), now);
            paidAt = null;
            shippedAt = null;
            deliveredAt = null;
        }

        if (OrderPaymentStatus.PENDING.equals(paymentStatus)
            && !OrderStatus.DELIVERED.equals(status)
            && !OrderStatus.SHIPPED.equals(status)
            && !OrderStatus.PROCESSING.equals(status)) {
            paidAt = null;
        }

        order.setPaidAt(paidAt);
        order.setShippedAt(shippedAt);
        order.setDeliveredAt(deliveredAt);
        order.setCancelledAt(cancelledAt);
        order.setUpdatedAt(lastRelevantTimestamp(new OrderState(status, paymentStatus, paidAt, shippedAt, deliveredAt, cancelledAt), createdAt));
    }

    private int bandForIndex(int index, int firstBandEnd, int secondBandEnd, int thirdBandEnd) {
        if (index < firstBandEnd) {
            return 0;
        }

        if (index < secondBandEnd) {
            return 1;
        }

        if (index < thirdBandEnd) {
            return 2;
        }

        return 3;
    }

    private LocalDateTime evenlyDistributedDate(
        LocalDateTime start,
        LocalDateTime end,
        int globalIndex,
        int bandStartIndex,
        int bandEndIndex,
        SplittableRandom random
    ) {
        int bandTotal = Math.max(1, bandEndIndex - bandStartIndex);
        int bandIndex = Math.max(0, globalIndex - bandStartIndex);

        if (bandTotal <= 1) {
            return randomBetween(random, start, end);
        }

        long totalSeconds = end.toEpochSecond(ZoneOffset.UTC) - start.toEpochSecond(ZoneOffset.UTC);
        long bucketSize = Math.max(1, totalSeconds / bandTotal);
        long bucketStart = start.toEpochSecond(ZoneOffset.UTC) + (bucketSize * bandIndex);
        long bucketEnd = Math.min(end.toEpochSecond(ZoneOffset.UTC), bucketStart + bucketSize - 1);

        if (bucketEnd <= bucketStart) {
            return LocalDateTime.ofEpochSecond(bucketStart, 0, ZoneOffset.UTC);
        }

        long chosen = random.nextLong(bucketStart, bucketEnd + 1);
        return LocalDateTime.ofEpochSecond(chosen, 0, ZoneOffset.UTC);
    }

    private long orderSeed(Order order, int index) {
        long idPart = order.getId() == null ? index + 1L : order.getId();
        long storePart = order.getItems() == null || order.getItems().isEmpty() || order.getItems().get(0).getStoreId() == null
            ? 0L
            : order.getItems().get(0).getStoreId();
        return idPart * 2_147_483_647L + storePart * 131L;
    }

    private LocalDateTime clampToNow(LocalDateTime value, LocalDateTime now) {
        return value.isAfter(now) ? now : value;
    }

    private List<Product> createStarterCatalog(Store store, List<Product> catalogTemplates) {
        if (catalogTemplates.isEmpty()) {
            return List.of();
        }

        int cloneCount = Math.min(12, catalogTemplates.size());
        SplittableRandom random = new SplittableRandom(store.getId() * 8_191L + 31L);
        Set<Integer> pickedIndexes = new HashSet<>();
        List<Product> clones = new ArrayList<>(cloneCount);
        LocalDateTime now = LocalDateTime.now();

        while (clones.size() < cloneCount) {
            int index = random.nextInt(catalogTemplates.size());
            if (!pickedIndexes.add(index)) {
                continue;
            }

            Product template = catalogTemplates.get(index);
            Product clone = new Product();
            clone.setStoreId(store.getId());
            clone.setCategoryId(template.getCategoryId());
            clone.setSku(truncate(String.format(Locale.US, "SEED-S%03d-P%03d", store.getId(), clones.size() + 1), 64));
            clone.setSlug(buildSeedSlug(store.getId(), template.getName(), clones.size() + 1));
            clone.setName(truncate(template.getName(), 180));
            clone.setShortDescription(truncate(template.getShortDescription(), 255));
            clone.setBrand(truncate(template.getBrand(), 100));
            clone.setPrice(template.getPrice() == null ? BigDecimal.valueOf(roundMoney(random.nextDouble(12, 240))) : template.getPrice());
            clone.setStockQuantity(Math.max(15, safeInt(template.getStockQuantity())));
            clone.setLowStockThreshold(Math.max(5, safeInt(template.getLowStockThreshold())));
            clone.setCurrency(truncate(safe(template.getCurrency()).isBlank() ? "USD" : template.getCurrency(), 3));
            clone.setIsActive(true);
            clone.setAverageRating(template.getAverageRating());
            clone.setReviewCount(Math.max(0, safeInt(template.getReviewCount())));
            clone.setImageUrl(template.getImageUrl());
            clone.setUpdatedAt(now);
            clones.add(clone);
        }

        return productRepository.saveAll(clones);
    }

    private List<OrderItem> generateItems(SplittableRandom random, List<Product> products) {
        int itemCount = Math.min(products.size(), random.nextInt(1, Math.min(5, products.size()) + 1));
        Set<Integer> pickedIndexes = new HashSet<>();
        List<OrderItem> items = new ArrayList<>(itemCount);

        while (items.size() < itemCount) {
            int index = random.nextInt(products.size());
            if (!pickedIndexes.add(index)) {
                continue;
            }

            Product product = products.get(index);
            int quantity = random.nextInt(1, Math.min(4, Math.max(2, safeInt(product.getStockQuantity()))) + 1);
            double unitPrice = product.getPrice() == null ? random.nextDouble(12, 250) : product.getPrice().doubleValue();
            double lineTotal = roundMoney(unitPrice * quantity);

            OrderItem item = new OrderItem();
            item.setProductId(product.getId());
            item.setStoreId(product.getStoreId());
            item.setQuantity(quantity);
            item.setPrice(roundMoney(unitPrice));
            item.setUnitPrice(roundMoney(unitPrice));
            item.setLineTotal(lineTotal);
            items.add(item);
        }

        return items;
    }

    private int deterministicTarget(Long storeId, int minOrders, int maxOrders) {
        if (storeId == null) {
            return minOrders;
        }

        return minOrders + new SplittableRandom(storeId * 4_099L + 17L).nextInt(maxOrders - minOrders + 1);
    }

    private LocalDateTime randomCreatedAt(SplittableRandom random, LocalDateTime now) {
        int bucket = random.nextInt(100);

        if (bucket < 40) {
            return randomBetween(random, now.minusDays(30), now.minusHours(1));
        }

        if (bucket < 70) {
            return randomBetween(random, now.minusMonths(6), now.minusDays(31));
        }

        if (bucket < 88) {
            return randomBetween(random, now.minusYears(1), now.minusMonths(6).minusDays(1));
        }

        return randomBetween(random, now.minusYears(10), now.minusYears(1).minusDays(1));
    }

    private LocalDateTime randomBetween(SplittableRandom random, LocalDateTime start, LocalDateTime end) {
        long startEpoch = start.toEpochSecond(ZoneOffset.UTC);
        long endEpoch = end.toEpochSecond(ZoneOffset.UTC);

        if (endEpoch <= startEpoch) {
            return start;
        }

        long seconds = random.nextLong(startEpoch, endEpoch + 1);
        return LocalDateTime.ofEpochSecond(seconds, 0, ZoneOffset.UTC);
    }

    private OrderState randomState(SplittableRandom random, LocalDateTime createdAt) {
        int roll = random.nextInt(100);
        LocalDateTime paidAt = createdAt.plusHours(random.nextInt(1, 24));
        LocalDateTime shippedAt = paidAt.plusHours(random.nextInt(6, 72));
        LocalDateTime deliveredAt = shippedAt.plusDays(random.nextInt(1, 10));
        LocalDateTime cancelledAt = createdAt.plusHours(random.nextInt(2, 48));

        if (roll < 52) {
            return new OrderState(OrderStatus.DELIVERED, OrderPaymentStatus.PAID, paidAt, shippedAt, deliveredAt, null);
        }

        if (roll < 76) {
            return new OrderState(OrderStatus.SHIPPED, OrderPaymentStatus.PAID, paidAt, shippedAt, null, null);
        }

        if (roll < 90) {
            return new OrderState(OrderStatus.PROCESSING, OrderPaymentStatus.PAID, paidAt, null, null, null);
        }

        if (roll < 97) {
            return new OrderState(OrderStatus.PENDING, OrderPaymentStatus.PENDING, null, null, null, null);
        }

        return new OrderState(OrderStatus.CANCELLED, OrderPaymentStatus.PENDING, null, null, null, cancelledAt);
    }

    private LocalDateTime lastRelevantTimestamp(OrderState state, LocalDateTime createdAt) {
        if (state.deliveredAt() != null) {
            return state.deliveredAt();
        }
        if (state.shippedAt() != null) {
            return state.shippedAt();
        }
        if (state.paidAt() != null) {
            return state.paidAt();
        }
        if (state.cancelledAt() != null) {
            return state.cancelledAt();
        }
        return createdAt;
    }

    private String buildOrderNumber(Long storeId, long sequence) {
        return String.format(Locale.US, "SEED-S%03d-%06d", storeId, sequence);
    }

    private String fullName(User customer, SplittableRandom random) {
        String firstName = safe(customer.getFirstName()).trim();
        String lastName = safe(customer.getLastName()).trim();
        String fullName = (firstName + " " + lastName).trim();
        return fullName.isBlank() ? pick(random, FIRST_NAMES) + " " + pick(random, LAST_NAMES) : fullName;
    }

    private String buildCustomerEmail(User customer, SplittableRandom random) {
        String email = safe(customer.getEmail()).trim();
        return email.isBlank()
            ? (pick(random, FIRST_NAMES) + "." + pick(random, LAST_NAMES) + "@seeded-demo.com").toLowerCase(Locale.ROOT)
            : email;
    }

    private String buildPhone(SplittableRandom random) {
        return String.format(
            Locale.US,
            "+1-%03d-%03d-%04d",
            random.nextInt(200, 999),
            random.nextInt(100, 999),
            random.nextInt(1000, 9999)
        );
    }

    private String buildStreet(SplittableRandom random) {
        return random.nextInt(10, 9999) + " " + pick(random, STREET_PREFIXES) + " " + pick(random, STREET_SUFFIXES);
    }

    private String buildPostalCode(SplittableRandom random) {
        return String.format(Locale.US, "%05d", random.nextInt(10000, 99999));
    }

    private String buildSeedSlug(Long storeId, String productName, int sequence) {
        String normalized = safe(productName)
            .toLowerCase(Locale.ROOT)
            .replaceAll("[^a-z0-9]+", "-")
            .replaceAll("(^-|-$)", "");
        String base = "store-" + storeId + "-" + normalized + "-" + sequence;
        return truncate(base, 180);
    }

    private String truncate(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }

        return value.substring(0, maxLength);
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }

    private int safeInt(Integer value) {
        return value == null ? 0 : value;
    }

    private double safeDouble(Double value) {
        return value == null ? 0 : value;
    }

    private double roundMoney(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    private <T> T pick(SplittableRandom random, T[] values) {
        return values[random.nextInt(values.length)];
    }

    public record SeedSummary(
        int totalStores,
        int storesUpdated,
        int storesBootstrappedFromEmptyCatalog,
        int storesSkippedWithoutProducts,
        long ordersCreated,
        long orderItemsCreated
    ) {}

    public record OrderDateRedistributionSummary(
        int ordersUpdated,
        LocalDateTime oldestBoundary,
        LocalDateTime newestBoundary,
        int within23Days,
        int within6Months,
        int within1Year
    ) {}

    private record OrderState(
        OrderStatus status,
        OrderPaymentStatus paymentStatus,
        LocalDateTime paidAt,
        LocalDateTime shippedAt,
        LocalDateTime deliveredAt,
        LocalDateTime cancelledAt
    ) {}
}
