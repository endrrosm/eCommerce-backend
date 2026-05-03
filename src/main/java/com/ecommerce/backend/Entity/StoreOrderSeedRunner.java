package com.ecommerce.backend.Entity;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.ecommerce.backend.service.StoreOrderSeedService;
import com.ecommerce.backend.service.StoreOrderSeedService.SeedSummary;

@Component
@ConditionalOnProperty(name = "app.seed.store-orders.enabled", havingValue = "true")
public class StoreOrderSeedRunner implements CommandLineRunner {

    private final StoreOrderSeedService storeOrderSeedService;

    @Value("${app.seed.store-orders.min-orders:100}")
    private int minOrdersPerStore;

    @Value("${app.seed.store-orders.max-orders:1000}")
    private int maxOrdersPerStore;

    public StoreOrderSeedRunner(StoreOrderSeedService storeOrderSeedService) {
        this.storeOrderSeedService = storeOrderSeedService;
    }

    @Override
    public void run(String... args) {
        SeedSummary summary = storeOrderSeedService.seedStores(minOrdersPerStore, maxOrdersPerStore);

        System.out.println("Store order seeding complete.");
        System.out.println("Total stores scanned: " + summary.totalStores());
        System.out.println("Stores updated: " + summary.storesUpdated());
        System.out.println("Stores bootstrapped with starter products: " + summary.storesBootstrappedFromEmptyCatalog());
        System.out.println("Stores skipped without products: " + summary.storesSkippedWithoutProducts());
        System.out.println("Orders created: " + summary.ordersCreated());
        System.out.println("Order items created: " + summary.orderItemsCreated());
    }
}
