package com.ecommerce.backend.Entity;

import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.ecommerce.backend.service.StoreOrderSeedService;
import com.ecommerce.backend.service.StoreOrderSeedService.OrderDateRedistributionSummary;

@Component
@ConditionalOnProperty(name = "app.seed.redistribute-order-dates.enabled", havingValue = "true")
public class OrderDateRedistributionRunner implements CommandLineRunner {

    private final StoreOrderSeedService storeOrderSeedService;

    public OrderDateRedistributionRunner(StoreOrderSeedService storeOrderSeedService) {
        this.storeOrderSeedService = storeOrderSeedService;
    }

    @Override
    public void run(String... args) {
        OrderDateRedistributionSummary summary = storeOrderSeedService.redistributeOrderDatesByRequestedBands();

        System.out.println("Order date redistribution complete.");
        System.out.println("Orders updated: " + summary.ordersUpdated());
        System.out.println("Oldest boundary: " + summary.oldestBoundary());
        System.out.println("Newest boundary: " + summary.newestBoundary());
        System.out.println("Orders within 23 days: " + summary.within23Days());
        System.out.println("Orders within 6 months: " + summary.within6Months());
        System.out.println("Orders within 1 year: " + summary.within1Year());
    }
}
