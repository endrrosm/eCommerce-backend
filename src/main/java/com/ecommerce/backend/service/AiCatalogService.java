package com.ecommerce.backend.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import com.ecommerce.backend.AiProductContext;
import com.ecommerce.backend.Entity.Category;
import com.ecommerce.backend.Product;
import com.ecommerce.backend.repository.CategoryRepository;
import com.ecommerce.backend.repository.ProductRepository;

@Service
public class AiCatalogService {
    private static final Set<String> STOP_WORDS = Set.of(
        "the", "and", "for", "with", "from", "that", "this", "your", "have", "show",
        "find", "want", "need", "about", "what", "which", "best", "good", "give",
        "list", "products", "product", "please", "under", "over", "than", "into",
        "are", "can", "you", "our", "app", "shop", "store", "price", "cheap", "premium",
        "me", "my", "lowest", "highest", "most", "least", "order", "orders",
        "review", "reviews", "reviewed", "reviewd", "rating", "ratings", "rated",
        "goster", "gostermis", "gosterir", "gosterin", "bana", "olan", "olanlar",
        "urun", "urunler", "kategori", "marka", "fiyati", "puani", "stok"
    );

    private final ProductRepository productRepository;
    private final CategoryRepository categoryRepository;

    public AiCatalogService(ProductRepository productRepository, CategoryRepository categoryRepository) {
        this.productRepository = productRepository;
        this.categoryRepository = categoryRepository;
    }

    public List<AiProductContext> findRelevantProducts(String query) {
        List<String> keywords = extractKeywords(query);
        Map<Long, AiProductContext> deduped = new LinkedHashMap<>();
        Map<Long, String> categoryNames = loadCategoryNames();

        if (keywords.isEmpty()) {
            addFallbackProducts(deduped, categoryNames);
            return rankProducts(new ArrayList<>(deduped.values()), query);
        }

        for (String keyword : keywords) {
            List<Product> products = productRepository
                .findByNameContainingIgnoreCaseOrShortDescriptionContainingIgnoreCase(
                    keyword,
                    keyword,
                    PageRequest.of(0, 12)
                )
                .getContent();

            for (Product product : products) {
                if (Boolean.FALSE.equals(product.getIsActive())) {
                    continue;
                }

                deduped.putIfAbsent(product.getId(), mapProduct(product, categoryNames));
                if (deduped.size() >= 24) {
                    break;
                }
            }
        }

        if (deduped.isEmpty()) {
            addFallbackProducts(deduped, categoryNames);
        }

        return rankProducts(new ArrayList<>(deduped.values()), query);
    }

    public String buildCatalogContext(String query) {
        List<AiProductContext> products = selectResponseProducts(query);
        if (products.isEmpty()) {
            return "No matching products were found in the authorized application catalog.";
        }

        StringBuilder builder = new StringBuilder();
        builder.append("Authorized product catalog excerpts:\n");
        for (AiProductContext product : products) {
            builder.append("- Slug: ").append(product.getSlug())
                .append(" | Name: ").append(product.getName())
                .append(" | Category: ").append(product.getCategoryName())
                .append(" | Brand: ").append(product.getBrand())
                .append(" | Price: ").append(product.getPrice()).append(" ").append(product.getCurrency())
                .append(" | Stock: ").append(product.getStockQuantity())
                .append(" | Rating: ").append(product.getAverageRating())
                .append(" | Review Count: ").append(product.getReviewCount())
                .append(" | Summary: ").append(product.getShortDescription())
                .append("\n");
        }

        return builder.toString();
    }

    public List<AiProductContext> selectResponseProducts(String query) {
        List<AiProductContext> ranked = applyReviewCountFilters(findRelevantProducts(query), query);
        int limit = extractLimit(query);
        if (ranked.size() <= limit) {
            return ranked;
        }
        return ranked.subList(0, limit);
    }

    private List<AiProductContext> rankProducts(List<AiProductContext> products, String query) {
        String normalized = safe(query).toLowerCase(Locale.ROOT);
        Comparator<AiProductContext> comparator;

        if (containsAny(normalized, "lowest", "cheapest", "budget", "affordable", "en ucuz", "en dusuk", "en düşük")) {
            comparator = Comparator.comparing(AiProductContext::getPrice, Comparator.nullsLast(Double::compareTo));
        } else if (containsAny(normalized, "highest", "most expensive", "premium", "en pahali", "en pahalı", "en yuksek", "en yüksek")) {
            comparator = Comparator.comparing(AiProductContext::getPrice, Comparator.nullsLast(Double::compareTo)).reversed();
        } else if (containsAny(
            normalized,
            "most rated",
            "most reviewed",
            "most reviewd",
            "review count",
            "rating count",
            "en cok oylanan",
            "en çok oylanan",
            "en cok degerlendirilen",
            "en çok değerlendirilen"
        )) {
            comparator = Comparator.comparing(AiProductContext::getReviewCount, Comparator.nullsLast(Integer::compareTo)).reversed()
                .thenComparing(AiProductContext::getAverageRating, Comparator.nullsLast(Double::compareTo)).reversed();
        } else if (containsAny(normalized, "top rated", "best rated", "highest rated", "rating", "puan", "yildiz", "yıldız")) {
            comparator = Comparator.comparing(AiProductContext::getAverageRating, Comparator.nullsLast(Double::compareTo)).reversed();
        } else {
            comparator = Comparator.comparing(AiProductContext::getStockQuantity, Comparator.nullsLast(Integer::compareTo)).reversed()
                .thenComparing(AiProductContext::getPrice, Comparator.nullsLast(Double::compareTo));
        }

        products.sort(comparator.thenComparing(AiProductContext::getName, Comparator.nullsLast(String::compareToIgnoreCase)));
        return products;
    }

    private int extractLimit(String query) {
        String normalized = safe(query).toLowerCase(Locale.ROOT);
        Integer explicitLimit = extractExplicitLimit(normalized);
        if (explicitLimit != null) {
            return explicitLimit;
        }

        if (containsAny(
            normalized,
            "one product",
            "one item",
            "single product",
            "single item",
            "tek urun",
            "tek ürün",
            "bir urun",
            "bir ürün"
        )) {
            return 1;
        }

        if (isMostReviewedOrRatedIntent(normalized)) {
            return hasPluralRankingHint(normalized) ? 3 : 1;
        }

        return 5;
    }

    private Integer extractExplicitLimit(String normalized) {
        String[] tokens = normalized.split("[^\\p{L}\\p{N}]+");
        for (int index = 0; index < tokens.length; index++) {
            String token = tokens[index];
            Integer tokenValue = parseCountToken(token);
            if (tokenValue == null || tokenValue <= 0) {
                continue;
            }

            String prev = index > 0 ? tokens[index - 1] : "";
            String next = index + 1 < tokens.length ? tokens[index + 1] : "";
            String nextTwo = index + 2 < tokens.length ? tokens[index + 2] : "";

            if (isReviewThresholdContext(prev, next, nextTwo)) {
                continue;
            }

            if (isResultLimitContext(prev, next, nextTwo) || index == 0) {
                return Math.min(tokenValue, 8);
            }
        }
        return null;
    }

    private boolean isMostReviewedOrRatedIntent(String normalized) {
        return containsAny(
            normalized,
            "most rated",
            "most reviewed",
            "most reviewd",
            "top rated",
            "highest rated",
            "review count",
            "rating count",
            "en cok oylanan",
            "en çok oylanan",
            "en cok degerlendirilen",
            "en çok değerlendirilen",
            "en fazla yorum alan",
            "en fazla degerlendirme alan",
            "en fazla değerlendirme alan"
        );
    }

    private boolean hasPluralRankingHint(String normalized) {
        return containsAny(
            normalized,
            "products",
            "items",
            "urunler",
            "ürünler",
            "alanlar",
            "alanlari",
            "alanları",
            "olanlar",
            "liste",
            "list"
        );
    }

    private List<AiProductContext> applyReviewCountFilters(List<AiProductContext> products, String query) {
        int minimumReviewCount = extractMinimumReviewCount(query);
        if (minimumReviewCount <= 0) {
            return products;
        }

        List<AiProductContext> filtered = products.stream()
            .filter(product -> product.getReviewCount() != null && product.getReviewCount() >= minimumReviewCount)
            .toList();

        return filtered.isEmpty() ? products : filtered;
    }

    private int extractMinimumReviewCount(String query) {
        String[] tokens = safe(query).toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+");
        for (int index = 0; index < tokens.length; index++) {
            Integer tokenValue = parseCountToken(tokens[index]);
            if (tokenValue == null || tokenValue <= 0) {
                continue;
            }

            String prev = index > 0 ? tokens[index - 1] : "";
            String prevTwo = index > 1 ? tokens[index - 2] : "";
            String next = index + 1 < tokens.length ? tokens[index + 1] : "";
            String nextTwo = index + 2 < tokens.length ? tokens[index + 2] : "";

            boolean thresholdPrefix = containsAny(
                prev + " " + tokens[index],
                "at least " + tokens[index],
                "minimum " + tokens[index],
                "min " + tokens[index]
            ) || containsAny(prevTwo + " " + prev, "at least", "minimum");

            boolean reviewSuffix = containsAny(next, "review", "reviews", "rating", "ratings")
                || containsAny(nextTwo, "review", "reviews", "rating", "ratings");

            if (thresholdPrefix && reviewSuffix) {
                return tokenValue;
            }
        }

        return 0;
    }

    private Integer parseCountToken(String token) {
        if (token == null || token.isBlank()) {
            return null;
        }

        if (token.matches("\\d+")) {
            try {
                return Integer.parseInt(token);
            } catch (NumberFormatException ignored) {
                return null;
            }
        }

        return switch (token) {
            case "one", "single", "bir", "tek" -> 1;
            case "two", "iki" -> 2;
            case "three", "uc", "üç" -> 3;
            case "four", "dort", "dört" -> 4;
            case "five", "bes", "beş" -> 5;
            case "six", "alti", "altı" -> 6;
            case "seven", "yedi" -> 7;
            case "eight", "sekiz" -> 8;
            default -> null;
        };
    }

    private boolean isReviewThresholdContext(String prev, String next, String nextTwo) {
        return containsAny(prev, "least", "minimum", "min", "least")
            || containsAny(next, "review", "reviews", "rating", "ratings")
            || containsAny(nextTwo, "review", "reviews", "rating", "ratings");
    }

    private boolean isResultLimitContext(String prev, String next, String nextTwo) {
        return containsAny(prev, "show", "give", "return", "list", "top")
            || containsAny(next, "product", "products", "item", "items", "sonuc", "sonuç", "tane")
            || containsAny(nextTwo, "product", "products", "item", "items", "sonuc", "sonuç", "tane");
    }

    private AiProductContext mapProduct(Product product, Map<Long, String> categoryNames) {
        return new AiProductContext(
            safe(product.getSlug()),
            safe(product.getName()),
            safe(product.getBrand()),
            safe(product.getShortDescription()),
            categoryNames.getOrDefault(product.getCategoryId(), "Uncategorized"),
            product.getPrice() != null ? product.getPrice().doubleValue() : null,
            product.getStockQuantity(),
            product.getAverageRating() != null ? product.getAverageRating().doubleValue() : null,
            product.getReviewCount(),
            safe(product.getImageUrl()),
            safe(product.getCurrency())
        );
    }

    private void addFallbackProducts(Map<Long, AiProductContext> deduped, Map<Long, String> categoryNames) {
        List<Product> fallbackProducts = productRepository.findAll(PageRequest.of(0, 24)).getContent();
        for (Product product : fallbackProducts) {
            if (Boolean.FALSE.equals(product.getIsActive())) {
                continue;
            }

            deduped.putIfAbsent(product.getId(), mapProduct(product, categoryNames));
            if (deduped.size() >= 24) {
                break;
            }
        }
    }

    private Map<Long, String> loadCategoryNames() {
        Map<Long, String> categoryNames = new HashMap<>();
        for (Category category : categoryRepository.findAll()) {
            categoryNames.put(category.getId(), safe(category.getName()));
        }
        return categoryNames;
    }

    private List<String> extractKeywords(String query) {
        LinkedHashSet<String> keywords = new LinkedHashSet<>();
        for (String rawToken : safe(query).split("[^\\p{L}\\p{N}]+")) {
            String token = normalizeSearchToken(rawToken);
            if (token.length() < 2 || STOP_WORDS.contains(token) || token.matches("\\d+")) {
                continue;
            }

            for (String variant : expandKeywordFamily(token)) {
                if (variant.length() < 2 || STOP_WORDS.contains(variant) || variant.matches("\\d+")) {
                    continue;
                }
                keywords.add(variant);
                if (keywords.size() >= 8) {
                    return new ArrayList<>(keywords);
                }
            }

            if (keywords.size() >= 4) {
                break;
            }
        }
        return new ArrayList<>(keywords);
    }

    private List<String> expandKeywordFamily(String token) {
        LinkedHashSet<String> variants = new LinkedHashSet<>();
        String canonical = canonicalSearchTerm(token);
        variants.add(canonical);

        if (containsAny(canonical, "klavye", "keyboard")) {
            variants.add("keyboard");
            variants.add("klavye");
        }
        if (containsAny(canonical, "fare", "mouse")) {
            variants.add("mouse");
            variants.add("fare");
        }
        if (containsAny(canonical, "monitor", "display", "ekran")) {
            variants.add("monitor");
            variants.add("display");
            variants.add("screen");
        }
        if (containsAny(canonical, "ekrankarti", "ekran karti", "gpu", "graphicscard", "graphics", "radeon", "geforce")) {
            variants.add("graphics");
            variants.add("graphics card");
            variants.add("gpu");
            variants.add("radeon");
            variants.add("geforce");
        }
        if (containsAny(canonical, "kulaklik", "headset", "headphone", "earbud")) {
            variants.add("headset");
            variants.add("headphone");
            variants.add("kulaklik");
        }
        if (containsAny(canonical, "mikrofon", "microphone")) {
            variants.add("microphone");
            variants.add("mikrofon");
        }
        if (containsAny(canonical, "jean", "kot", "pantolon", "pants", "trouser")) {
            variants.add("jean");
            variants.add("jeans");
            variants.add("pants");
            variants.add("trouser");
            variants.add("pantolon");
            variants.add("kot");
        }
        if (containsAny(canonical, "ayakkabi", "shoe", "shoes", "sneaker")) {
            variants.add("shoe");
            variants.add("shoes");
            variants.add("sneaker");
            variants.add("ayakkabi");
        }
        if (containsAny(canonical, "tisort", "tshirt", "tee", "gomlek", "shirt")) {
            variants.add("tshirt");
            variants.add("tee");
            variants.add("shirt");
            variants.add("gomlek");
            variants.add("tisort");
        }

        return new ArrayList<>(variants);
    }

    private String canonicalSearchTerm(String token) {
        String normalized = normalizeSearchToken(token);
        if (normalized.endsWith("leri") || normalized.endsWith("lari")) {
            normalized = normalized.substring(0, normalized.length() - 4);
        } else if (normalized.endsWith("ler") || normalized.endsWith("lar")) {
            normalized = normalized.substring(0, normalized.length() - 3);
        }

        if (normalized.endsWith("si") || normalized.endsWith("su") || normalized.endsWith("su")
            || normalized.endsWith("yi") || normalized.endsWith("yu") || normalized.endsWith("ya")) {
            normalized = normalized.substring(0, normalized.length() - 2);
        }

        return normalized;
    }

    private String normalizeSearchToken(String token) {
        return safe(token)
            .toLowerCase(Locale.ROOT)
            .replace('ı', 'i')
            .replace('ğ', 'g')
            .replace('ü', 'u')
            .replace('ş', 's')
            .replace('ö', 'o')
            .replace('ç', 'c');
    }

    private boolean containsAny(String value, String... candidates) {
        for (String candidate : candidates) {
            if (value.contains(candidate)) {
                return true;
            }
        }
        return false;
    }

    private String safe(String value) {
        return value == null ? "" : value.replaceAll("\\s+", " ").trim();
    }
}
