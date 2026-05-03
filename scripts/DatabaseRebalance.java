import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

public class DatabaseRebalance {
    private static final String URL = "jdbc:mysql://localhost:3306/ecommercedata?createDatabaseIfNotExist=true";
    private static final String USER = "root";
    private static final String PASSWORD = "";
    private static final int TARGET_INDIVIDUAL_USERS = 320;

    public static void main(String[] args) throws Exception {
        Class.forName("com.mysql.cj.jdbc.Driver");

        try (Connection connection = DriverManager.getConnection(URL, USER, PASSWORD)) {
            connection.setAutoCommit(false);

            try {
                Map<String, Long> before = collectCounts(connection);
                rebalance(connection);
                Map<String, Long> after = collectCounts(connection);
                connection.commit();

                System.out.println("Database rebalance completed.");
                printCounts("Before", before);
                printCounts("After", after);
            } catch (Exception ex) {
                connection.rollback();
                throw ex;
            }
        }
    }

    private static void rebalance(Connection connection) throws SQLException {
        List<CategoryRecord> subcategories = loadSubcategories(connection);
        List<StoreRecord> rankedStores = loadRankedStores(connection);
        List<Long> allCorporateUsers = loadUserIdsByRole(connection, "CORPORATE");
        List<Long> allIndividualUsers = loadUserIdsByRole(connection, "INDIVIDUAL");

        if (rankedStores.size() < subcategories.size()) {
            throw new IllegalStateException("Not enough stores to map each subcategory to one store.");
        }
        if (allCorporateUsers.size() < subcategories.size()) {
            throw new IllegalStateException("Not enough corporate users to keep one owner per store.");
        }

        List<StoreRecord> keepStores = rankedStores.subList(0, subcategories.size());
        List<Long> keepStoreIds = keepStores.stream().map(StoreRecord::id).toList();
        List<Long> keepCorporateUsers = buildKeptCorporateUsers(keepStores, allCorporateUsers, subcategories.size());

        assignStoresToSubcategories(connection, subcategories, keepStores, keepCorporateUsers);
        transferCorporateReferences(connection, keepCorporateUsers);
        redistributeIndividualReferences(connection, allIndividualUsers);

        execute(connection, """
            UPDATE order_items oi
            JOIN products p ON p.id = oi.product_id
            SET oi.store_id = p.store_id
            """);

        execute(connection, "SET FOREIGN_KEY_CHECKS=0");
        try {
            deleteStoresNotIn(connection, keepStoreIds);
            deleteUsersNotIn(connection, "CORPORATE", keepCorporateUsers);
            deleteUsersNotIn(connection, "INDIVIDUAL", loadKeptIndividualUsers(connection));
        } finally {
            execute(connection, "SET FOREIGN_KEY_CHECKS=1");
        }

        recalculateProductReviewStats(connection);
    }

    private static void assignStoresToSubcategories(
        Connection connection,
        List<CategoryRecord> subcategories,
        List<StoreRecord> keepStores,
        List<Long> keepCorporateUsers
    ) throws SQLException {
        try (PreparedStatement updateStore = connection.prepareStatement(
                "UPDATE stores SET owner_id = ?, name = ? WHERE id = ?");
             PreparedStatement updateProducts = connection.prepareStatement(
                "UPDATE products SET store_id = ? WHERE category_id = ?")) {
            for (int i = 0; i < subcategories.size(); i++) {
                CategoryRecord category = subcategories.get(i);
                StoreRecord store = keepStores.get(i);
                Long ownerId = keepCorporateUsers.get(i);

                updateStore.setLong(1, ownerId);
                updateStore.setString(2, category.name() + " Store");
                updateStore.setLong(3, store.id());
                updateStore.addBatch();

                updateProducts.setLong(1, store.id());
                updateProducts.setLong(2, category.id());
                updateProducts.addBatch();
            }

            updateStore.executeBatch();
            updateProducts.executeBatch();
        }
    }

    private static void transferCorporateReferences(Connection connection, List<Long> keepCorporateUsers) throws SQLException {
        List<Long> allCorporateUsers = loadUserIdsByRole(connection, "CORPORATE");
        Set<Long> keepSet = new LinkedHashSet<>(keepCorporateUsers);
        List<Long> deletedCorporateUsers = allCorporateUsers.stream()
            .filter(userId -> !keepSet.contains(userId))
            .toList();

        if (deletedCorporateUsers.isEmpty()) {
            return;
        }

        createTransferTable(connection, "corporate_user_transfer", deletedCorporateUsers, keepCorporateUsers);
        execute(connection, """
            UPDATE orders o
            JOIN corporate_user_transfer t ON t.old_id = o.user_id
            SET o.user_id = t.new_id
            """);
        execute(connection, """
            UPDATE reviews r
            JOIN corporate_user_transfer t ON t.old_id = r.user_id
            SET r.user_id = t.new_id
            """);
    }

    private static void redistributeIndividualReferences(Connection connection, List<Long> allIndividualUsers) throws SQLException {
        List<Long> keepIndividuals = chooseKeptIndividualUsers(connection, allIndividualUsers);
        createTransferTable(
            connection,
            "individual_user_transfer",
            allIndividualUsers.stream().filter(userId -> !keepIndividuals.contains(userId)).toList(),
            keepIndividuals
        );

        execute(connection, """
            UPDATE orders o
            JOIN individual_user_transfer t ON t.old_id = o.user_id
            SET o.user_id = t.new_id
            """);
        execute(connection, """
            UPDATE reviews r
            JOIN individual_user_transfer t ON t.old_id = r.user_id
            SET r.user_id = t.new_id
            """);

        execute(connection, "DROP TEMPORARY TABLE IF EXISTS keep_individual_users");
        execute(connection, "CREATE TEMPORARY TABLE keep_individual_users (id BIGINT PRIMARY KEY)");
        try (PreparedStatement insert = connection.prepareStatement("INSERT INTO keep_individual_users (id) VALUES (?)")) {
            for (Long userId : keepIndividuals) {
                insert.setLong(1, userId);
                insert.addBatch();
            }
            insert.executeBatch();
        }
    }

    private static List<Long> chooseKeptIndividualUsers(Connection connection, List<Long> allIndividualUsers) throws SQLException {
        Map<Long, Integer> orderCounts = loadGroupedCounts(connection, "SELECT user_id, COUNT(*) FROM orders WHERE user_id IS NOT NULL GROUP BY user_id");
        Map<Long, Integer> reviewCounts = loadGroupedCounts(connection, "SELECT user_id, COUNT(*) FROM reviews WHERE user_id IS NOT NULL GROUP BY user_id");

        List<Long> sorted = new ArrayList<>(allIndividualUsers);
        sorted.sort(Comparator
            .comparingInt((Long userId) -> orderCounts.getOrDefault(userId, 0) + reviewCounts.getOrDefault(userId, 0))
            .reversed()
            .thenComparingLong(Long::longValue));

        int target = Math.min(TARGET_INDIVIDUAL_USERS, sorted.size());
        if (target == 0) {
            return List.of();
        }

        return new ArrayList<>(sorted.subList(0, target));
    }

    private static List<Long> loadKeptIndividualUsers(Connection connection) throws SQLException {
        List<Long> kept = new ArrayList<>();
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery("SELECT id FROM keep_individual_users ORDER BY id")) {
            while (resultSet.next()) {
                kept.add(resultSet.getLong(1));
            }
        }
        return kept;
    }

    private static List<Long> buildKeptCorporateUsers(List<StoreRecord> keepStores, List<Long> allCorporateUsers, int targetCount) {
        LinkedHashSet<Long> kept = keepStores.stream()
            .map(StoreRecord::ownerId)
            .filter(ownerId -> ownerId != null && allCorporateUsers.contains(ownerId))
            .collect(Collectors.toCollection(LinkedHashSet::new));

        for (Long userId : allCorporateUsers) {
            if (kept.size() >= targetCount) {
                break;
            }
            kept.add(userId);
        }

        return new ArrayList<>(kept).subList(0, targetCount);
    }

    private static void createTransferTable(
        Connection connection,
        String tableName,
        List<Long> oldIds,
        List<Long> newIds
    ) throws SQLException {
        execute(connection, "DROP TEMPORARY TABLE IF EXISTS " + tableName);
        execute(connection, "CREATE TEMPORARY TABLE " + tableName + " (old_id BIGINT PRIMARY KEY, new_id BIGINT NOT NULL)");

        if (oldIds.isEmpty() || newIds.isEmpty()) {
            return;
        }

        try (PreparedStatement insert = connection.prepareStatement(
            "INSERT INTO " + tableName + " (old_id, new_id) VALUES (?, ?)")) {
            int index = 0;
            for (Long oldId : oldIds) {
                Long newId = newIds.get(index % newIds.size());
                insert.setLong(1, oldId);
                insert.setLong(2, newId);
                insert.addBatch();
                index++;
            }
            insert.executeBatch();
        }
    }

    private static void deleteStoresNotIn(Connection connection, List<Long> keepStoreIds) throws SQLException {
        String sql = "DELETE FROM stores WHERE id NOT IN (" + joinIds(keepStoreIds) + ")";
        execute(connection, sql);
    }

    private static void deleteUsersNotIn(Connection connection, String roleType, List<Long> keepUserIds) throws SQLException {
        if (keepUserIds.isEmpty()) {
            return;
        }
        String sql = "DELETE FROM users WHERE role_type = '" + roleType + "' AND id NOT IN (" + joinIds(keepUserIds) + ")";
        execute(connection, sql);
    }

    private static String joinIds(List<Long> ids) {
        return ids.stream().map(String::valueOf).collect(Collectors.joining(","));
    }

    private static List<CategoryRecord> loadSubcategories(Connection connection) throws SQLException {
        List<CategoryRecord> categories = new ArrayList<>();
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(
                 "SELECT id, name FROM categories WHERE parent_id IS NOT NULL ORDER BY id")) {
            while (resultSet.next()) {
                categories.add(new CategoryRecord(resultSet.getLong(1), resultSet.getString(2)));
            }
        }
        return categories;
    }

    private static List<StoreRecord> loadRankedStores(Connection connection) throws SQLException {
        List<StoreRecord> stores = new ArrayList<>();
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery("""
                 SELECT
                     s.id,
                     s.owner_id,
                     s.name,
                     COUNT(DISTINCT p.id) AS product_count,
                     COUNT(DISTINCT oi.id) AS item_count
                 FROM stores s
                 LEFT JOIN products p ON p.store_id = s.id
                 LEFT JOIN order_items oi ON oi.store_id = s.id
                 GROUP BY s.id, s.owner_id, s.name
                 ORDER BY product_count DESC, item_count DESC, s.id ASC
                 """)) {
            while (resultSet.next()) {
                stores.add(new StoreRecord(
                    resultSet.getLong(1),
                    resultSet.getObject(2) == null ? null : resultSet.getLong(2),
                    resultSet.getString(3)
                ));
            }
        }
        return stores;
    }

    private static List<Long> loadUserIdsByRole(Connection connection, String roleType) throws SQLException {
        List<Long> userIds = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT id FROM users WHERE role_type = ? ORDER BY id")) {
            statement.setString(1, roleType);
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    userIds.add(resultSet.getLong(1));
                }
            }
        }
        return userIds;
    }

    private static Map<Long, Integer> loadGroupedCounts(Connection connection, String sql) throws SQLException {
        Map<Long, Integer> counts = new HashMap<>();
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            while (resultSet.next()) {
                counts.put(resultSet.getLong(1), resultSet.getInt(2));
            }
        }
        return counts;
    }

    private static void recalculateProductReviewStats(Connection connection) throws SQLException {
        execute(connection, """
            UPDATE products p
            LEFT JOIN (
                SELECT
                    product_id,
                    COUNT(*) AS review_count,
                    ROUND(AVG(star_rating), 2) AS average_rating
                FROM reviews
                WHERE product_id IS NOT NULL
                GROUP BY product_id
            ) stats ON stats.product_id = p.id
            SET
                p.review_count = COALESCE(stats.review_count, 0),
                p.average_rating = COALESCE(stats.average_rating, 0)
            """);
    }

    private static Map<String, Long> collectCounts(Connection connection) throws SQLException {
        Map<String, Long> counts = new LinkedHashMap<>();
        counts.put("stores", count(connection, "SELECT COUNT(*) FROM stores"));
        counts.put("subcategories", count(connection, "SELECT COUNT(*) FROM categories WHERE parent_id IS NOT NULL"));
        counts.put("corporate_users", count(connection, "SELECT COUNT(*) FROM users WHERE role_type = 'CORPORATE'"));
        counts.put("individual_users", count(connection, "SELECT COUNT(*) FROM users WHERE role_type = 'INDIVIDUAL'"));
        counts.put("products", count(connection, "SELECT COUNT(*) FROM products"));
        counts.put("orders", count(connection, "SELECT COUNT(*) FROM orders"));
        counts.put("order_items", count(connection, "SELECT COUNT(*) FROM order_items"));
        counts.put("reviews", count(connection, "SELECT COUNT(*) FROM reviews"));
        return counts;
    }

    private static long count(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            resultSet.next();
            return resultSet.getLong(1);
        }
    }

    private static void execute(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private static void printCounts(String label, Map<String, Long> counts) {
        System.out.println(label + " row counts:");
        counts.forEach((table, count) -> System.out.println(" - " + table + ": " + count));
    }

    private record CategoryRecord(Long id, String name) {
    }

    private record StoreRecord(Long id, Long ownerId, String name) {
    }
}
