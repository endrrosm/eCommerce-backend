import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

public class DatabaseTrimEmptyCategories {
    private static final String URL = "jdbc:mysql://localhost:3306/ecommercedata?createDatabaseIfNotExist=true";
    private static final String USER = "root";
    private static final String PASSWORD = "";

    public static void main(String[] args) throws Exception {
        Class.forName("com.mysql.cj.jdbc.Driver");

        try (Connection connection = DriverManager.getConnection(URL, USER, PASSWORD)) {
            connection.setAutoCommit(false);

            try {
                List<EmptyCategoryRecord> emptyCategories = loadEmptySubcategories(connection);
                if (emptyCategories.isEmpty()) {
                    System.out.println("No empty subcategories were found.");
                } else {
                    for (EmptyCategoryRecord record : emptyCategories) {
                        deleteStoreIfUnused(connection, record.storeId());
                        deleteCategory(connection, record.categoryId());
                        deleteCorporateUserIfUnused(connection, record.ownerId());
                        System.out.println("Removed empty subcategory: " + record.categoryName());
                    }
                }

                normalizeStorelessCorporateUsers(connection);
                connection.commit();
                printCounts(connection);
            } catch (Exception ex) {
                connection.rollback();
                throw ex;
            }
        }
    }

    private static List<EmptyCategoryRecord> loadEmptySubcategories(Connection connection) throws SQLException {
        List<EmptyCategoryRecord> records = new ArrayList<>();
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery("""
                 SELECT
                     c.id,
                     c.name,
                     s.id,
                     s.owner_id
                 FROM categories c
                 LEFT JOIN stores s ON s.name = CONCAT(c.name, ' Store')
                 LEFT JOIN products p ON p.category_id = c.id
                 WHERE c.parent_id IS NOT NULL
                 GROUP BY c.id, c.name, s.id, s.owner_id
                 HAVING COUNT(p.id) = 0
                 ORDER BY c.id
                 """)) {
            while (resultSet.next()) {
                records.add(new EmptyCategoryRecord(
                    resultSet.getLong(1),
                    resultSet.getString(2),
                    resultSet.getObject(3) == null ? null : resultSet.getLong(3),
                    resultSet.getObject(4) == null ? null : resultSet.getLong(4)
                ));
            }
        }
        return records;
    }

    private static void deleteStoreIfUnused(Connection connection, Long storeId) throws SQLException {
        if (storeId == null) {
            return;
        }

        long productCount = count(connection, "SELECT COUNT(*) FROM products WHERE store_id = " + storeId);
        long orderItemCount = count(connection, "SELECT COUNT(*) FROM order_items WHERE store_id = " + storeId);
        if (productCount > 0 || orderItemCount > 0) {
            return;
        }

        execute(connection, "DELETE FROM stores WHERE id = " + storeId);
    }

    private static void deleteCategory(Connection connection, Long categoryId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("DELETE FROM categories WHERE id = ?")) {
            statement.setLong(1, categoryId);
            statement.executeUpdate();
        }
    }

    private static void deleteCorporateUserIfUnused(Connection connection, Long ownerId) throws SQLException {
        if (ownerId == null) {
            return;
        }

        long storeCount = count(connection, "SELECT COUNT(*) FROM stores WHERE owner_id = " + ownerId);
        long orderCount = count(connection, "SELECT COUNT(*) FROM orders WHERE user_id = " + ownerId);
        long reviewCount = count(connection, "SELECT COUNT(*) FROM reviews WHERE user_id = " + ownerId);

        if (storeCount == 0 && orderCount == 0 && reviewCount == 0) {
            try (PreparedStatement statement = connection.prepareStatement(
                    "DELETE FROM users WHERE id = ? AND role_type = 'CORPORATE'")) {
                statement.setLong(1, ownerId);
                statement.executeUpdate();
            }
        }
    }

    private static void normalizeStorelessCorporateUsers(Connection connection) throws SQLException {
        Long fallbackOwnerId = null;
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery("SELECT owner_id FROM stores WHERE owner_id IS NOT NULL ORDER BY id LIMIT 1")) {
            if (resultSet.next()) {
                fallbackOwnerId = resultSet.getLong(1);
            }
        }

        if (fallbackOwnerId == null) {
            return;
        }

        List<Long> storelessCorporateUsers = new ArrayList<>();
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery("""
                 SELECT u.id
                 FROM users u
                 LEFT JOIN stores s ON s.owner_id = u.id
                 WHERE u.role_type = 'CORPORATE'
                   AND s.id IS NULL
                 ORDER BY u.id
                 """)) {
            while (resultSet.next()) {
                storelessCorporateUsers.add(resultSet.getLong(1));
            }
        }

        for (Long userId : storelessCorporateUsers) {
            if (userId.equals(fallbackOwnerId)) {
                continue;
            }

            execute(connection, "UPDATE orders SET user_id = " + fallbackOwnerId + " WHERE user_id = " + userId);
            execute(connection, "UPDATE reviews SET user_id = " + fallbackOwnerId + " WHERE user_id = " + userId);

            try (PreparedStatement statement = connection.prepareStatement(
                    "DELETE FROM users WHERE id = ? AND role_type = 'CORPORATE'")) {
                statement.setLong(1, userId);
                statement.executeUpdate();
            }
        }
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

    private static void printCounts(Connection connection) throws SQLException {
        System.out.println("stores=" + count(connection, "SELECT COUNT(*) FROM stores"));
        System.out.println("subcategories=" + count(connection, "SELECT COUNT(*) FROM categories WHERE parent_id IS NOT NULL"));
        System.out.println("corporate_users=" + count(connection, "SELECT COUNT(*) FROM users WHERE role_type = 'CORPORATE'"));
    }

    private record EmptyCategoryRecord(Long categoryId, String categoryName, Long storeId, Long ownerId) {
    }
}
