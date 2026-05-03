import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class DatabaseMaintenance {
    private static final String DEFAULT_URL =
        "jdbc:mysql://localhost:3306/ecommercedata?createDatabaseIfNotExist=true&allowMultiQueries=true";
    private static final String DEFAULT_USER = "root";
    private static final String DEFAULT_PASSWORD = "";

    public static void main(String[] args) throws Exception {
        String url = env("SPRING_DATASOURCE_URL", DEFAULT_URL);
        String user = env("SPRING_DATASOURCE_USERNAME", DEFAULT_USER);
        String password = env("SPRING_DATASOURCE_PASSWORD", DEFAULT_PASSWORD);

        Class.forName("com.mysql.cj.jdbc.Driver");

        try (Connection connection = DriverManager.getConnection(url, user, password)) {
            connection.setAutoCommit(false);

            try {
                Map<String, Long> before = collectCounts(connection);
                migrateStoreOwnership(connection);
                pruneData(connection);
                recalculateProductReviewStats(connection);
                Map<String, Long> after = collectCounts(connection);
                connection.commit();

                System.out.println("Database maintenance completed.");
                printCounts("Before", before);
                printCounts("After", after);
            } catch (Exception ex) {
                connection.rollback();
                throw ex;
            }
        }
    }

    private static void migrateStoreOwnership(Connection connection) throws SQLException {
        if (!hasColumn(connection, "order_items", "store_id")) {
            execute(connection, "ALTER TABLE order_items ADD COLUMN store_id BIGINT NULL AFTER product_image_url");
        }

        if (hasColumn(connection, "orders", "store_id")) {
            execute(connection, """
                UPDATE order_items oi
                LEFT JOIN products p ON p.id = oi.product_id
                LEFT JOIN orders o ON o.id = oi.order_id
                SET oi.store_id = COALESCE(oi.store_id, p.store_id, o.store_id)
                WHERE oi.store_id IS NULL
                """);
        } else {
            execute(connection, """
                UPDATE order_items oi
                LEFT JOIN products p ON p.id = oi.product_id
                SET oi.store_id = COALESCE(oi.store_id, p.store_id)
                WHERE oi.store_id IS NULL
                """);
        }

        execute(connection, "ALTER TABLE order_items MODIFY COLUMN store_id BIGINT NOT NULL");

        if (!hasIndex(connection, "order_items", "idx_order_items_store_id")) {
            execute(connection, "CREATE INDEX idx_order_items_store_id ON order_items (store_id)");
        }

        if (hasColumn(connection, "orders", "store_id")) {
            dropForeignKeysForColumn(connection, "orders", "store_id");
            execute(connection, "ALTER TABLE orders DROP COLUMN store_id");
        }
    }

    private static void pruneData(Connection connection) throws SQLException {
        execute(connection, "SET FOREIGN_KEY_CHECKS=0");
        try {
            pruneOrders(connection);
            pruneReviews(connection);
            pruneProducts(connection);
        } finally {
            execute(connection, "SET FOREIGN_KEY_CHECKS=1");
        }
    }

    private static void pruneOrders(Connection connection) throws SQLException {
        execute(connection, "DROP TEMPORARY TABLE IF EXISTS keep_orders");
        execute(connection, """
            CREATE TEMPORARY TABLE keep_orders AS
            SELECT id
            FROM orders
            WHERE MOD(id, 10) = 0
            """);

        if (countRows(connection, "keep_orders") == 0 && countRows(connection, "orders") > 0) {
            execute(connection, """
                INSERT INTO keep_orders (id)
                SELECT MAX(id)
                FROM orders
                WHERE id IS NOT NULL
                """);
        }

        execute(connection, """
            DELETE oi
            FROM order_items oi
            LEFT JOIN keep_orders ko ON ko.id = oi.order_id
            WHERE ko.id IS NULL
            """);

        execute(connection, """
            DELETE o
            FROM orders o
            LEFT JOIN keep_orders ko ON ko.id = o.id
            WHERE ko.id IS NULL
            """);
    }

    private static void pruneReviews(Connection connection) throws SQLException {
        if (!tableExists(connection, "reviews")) {
            return;
        }

        execute(connection, "DROP TEMPORARY TABLE IF EXISTS keep_reviews");
        execute(connection, """
            CREATE TEMPORARY TABLE keep_reviews AS
            SELECT id
            FROM reviews
            WHERE MOD(id, 10) = 0
            """);

        if (countRows(connection, "keep_reviews") == 0 && countRows(connection, "reviews") > 0) {
            execute(connection, """
                INSERT INTO keep_reviews (id)
                SELECT MAX(id)
                FROM reviews
                WHERE id IS NOT NULL
                """);
        }

        execute(connection, """
            DELETE r
            FROM reviews r
            LEFT JOIN keep_reviews kr ON kr.id = r.id
            WHERE kr.id IS NULL
            """);
    }

    private static void pruneProducts(Connection connection) throws SQLException {
        execute(connection, "DROP TEMPORARY TABLE IF EXISTS keep_products");
        execute(connection, """
            CREATE TEMPORARY TABLE keep_products AS
            SELECT DISTINCT id
            FROM (
                SELECT p.id
                FROM products p
                WHERE MOD(p.id, 10) = 0

                UNION

                SELECT oi.product_id
                FROM order_items oi
                WHERE oi.product_id IS NOT NULL

                UNION

                SELECT r.product_id
                FROM reviews r
                WHERE r.product_id IS NOT NULL
            ) kept
            """);

        if (countRows(connection, "keep_products") == 0 && countRows(connection, "products") > 0) {
            execute(connection, """
                INSERT INTO keep_products (id)
                SELECT MAX(id)
                FROM products
                WHERE id IS NOT NULL
                """);
        }

        execute(connection, """
            DELETE p
            FROM products p
            LEFT JOIN keep_products kp ON kp.id = p.id
            WHERE kp.id IS NULL
            """);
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
        counts.put("users", tableExists(connection, "users") ? countRows(connection, "users") : -1L);
        counts.put("stores", tableExists(connection, "stores") ? countRows(connection, "stores") : -1L);
        counts.put("categories", tableExists(connection, "categories") ? countRows(connection, "categories") : -1L);
        counts.put("products", tableExists(connection, "products") ? countRows(connection, "products") : -1L);
        counts.put("orders", tableExists(connection, "orders") ? countRows(connection, "orders") : -1L);
        counts.put("order_items", tableExists(connection, "order_items") ? countRows(connection, "order_items") : -1L);
        counts.put("reviews", tableExists(connection, "reviews") ? countRows(connection, "reviews") : -1L);
        return counts;
    }

    private static long countRows(Connection connection, String tableName) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery("SELECT COUNT(*) FROM " + tableName)) {
            resultSet.next();
            return resultSet.getLong(1);
        }
    }

    private static boolean tableExists(Connection connection, String tableName) throws SQLException {
        String sql = """
            SELECT COUNT(*)
            FROM information_schema.TABLES
            WHERE TABLE_SCHEMA = DATABASE()
              AND TABLE_NAME = '%s'
            """.formatted(tableName);

        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            resultSet.next();
            return resultSet.getLong(1) > 0;
        }
    }

    private static boolean hasColumn(Connection connection, String tableName, String columnName) throws SQLException {
        String sql = """
            SELECT COUNT(*)
            FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE()
              AND TABLE_NAME = '%s'
              AND COLUMN_NAME = '%s'
            """.formatted(tableName, columnName);

        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            resultSet.next();
            return resultSet.getLong(1) > 0;
        }
    }

    private static boolean hasIndex(Connection connection, String tableName, String indexName) throws SQLException {
        String sql = """
            SELECT COUNT(*)
            FROM information_schema.STATISTICS
            WHERE TABLE_SCHEMA = DATABASE()
              AND TABLE_NAME = '%s'
              AND INDEX_NAME = '%s'
            """.formatted(tableName, indexName);

        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            resultSet.next();
            return resultSet.getLong(1) > 0;
        }
    }

    private static void dropForeignKeysForColumn(Connection connection, String tableName, String columnName) throws SQLException {
        String sql = """
            SELECT DISTINCT CONSTRAINT_NAME
            FROM information_schema.KEY_COLUMN_USAGE
            WHERE TABLE_SCHEMA = DATABASE()
              AND TABLE_NAME = '%s'
              AND COLUMN_NAME = '%s'
              AND REFERENCED_TABLE_NAME IS NOT NULL
            """.formatted(tableName, columnName);

        List<String> constraintNames = new ArrayList<>();
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            while (resultSet.next()) {
                constraintNames.add(resultSet.getString(1));
            }
        }

        for (String constraintName : constraintNames) {
            execute(connection, "ALTER TABLE " + tableName + " DROP FOREIGN KEY " + constraintName);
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

    private static String env(String key, String fallback) {
        String value = System.getenv(key);
        return value == null || value.isBlank() ? fallback : value;
    }
}
