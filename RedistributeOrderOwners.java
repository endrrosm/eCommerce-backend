import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

public class RedistributeOrderOwners {
    private record UserRow(long id, String fullName, String email) {}
    private record OrderRow(long id) {}

    public static void main(String[] args) throws Exception {
        String url = "jdbc:mysql://localhost:3306/ecommercedata?createDatabaseIfNotExist=true";
        String username = "root";
        String password = "";

        try (Connection connection = DriverManager.getConnection(url, username, password)) {
            List<UserRow> users = loadUsers(connection);
            List<OrderRow> orders = loadOrders(connection);

            if (users.isEmpty()) {
                throw new IllegalStateException("No eligible users found for redistribution.");
            }
            if (orders.isEmpty()) {
                System.out.println("No orders found.");
                return;
            }

            System.out.println("Eligible users: " + users.size());
            System.out.println("Orders to redistribute: " + orders.size());
            System.out.println("Before:");
            printTopOwners(connection);

            String updateSql = """
                UPDATE orders
                SET user_id = ?, customer_name = ?, customer_email = ?
                WHERE id = ?
                """;

            connection.setAutoCommit(false);
            try (PreparedStatement statement = connection.prepareStatement(updateSql)) {
                for (int index = 0; index < orders.size(); index++) {
                    OrderRow order = orders.get(index);
                    UserRow user = users.get(index % users.size());

                    statement.setLong(1, user.id());
                    statement.setString(2, user.fullName());
                    statement.setString(3, user.email());
                    statement.setLong(4, order.id());
                    statement.addBatch();
                }

                int[] updated = statement.executeBatch();
                connection.commit();
                System.out.println("Updated orders: " + updated.length);
            } catch (Exception ex) {
                connection.rollback();
                throw ex;
            } finally {
                connection.setAutoCommit(true);
            }

            System.out.println("After:");
            printTopOwners(connection);
        }
    }

    private static List<UserRow> loadUsers(Connection connection) throws Exception {
        String sql = """
            SELECT id,
                   TRIM(CONCAT(COALESCE(first_name, ''), ' ', COALESCE(last_name, ''))) AS full_name,
                   email
            FROM users
            WHERE email IS NOT NULL
              AND email <> ''
              AND (role_type IS NULL OR role_type <> 'ADMIN')
            ORDER BY id
            """;

        List<UserRow> users = new ArrayList<>();
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            while (resultSet.next()) {
                String fullName = resultSet.getString("full_name");
                if (fullName == null || fullName.isBlank()) {
                    fullName = resultSet.getString("email");
                }
                users.add(new UserRow(
                    resultSet.getLong("id"),
                    fullName,
                    resultSet.getString("email")
                ));
            }
        }
        return users;
    }

    private static List<OrderRow> loadOrders(Connection connection) throws Exception {
        String sql = "SELECT id FROM orders ORDER BY id";
        List<OrderRow> orders = new ArrayList<>();
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            while (resultSet.next()) {
                orders.add(new OrderRow(resultSet.getLong("id")));
            }
        }
        return orders;
    }

    private static void printTopOwners(Connection connection) throws Exception {
        String sql = """
            SELECT user_id, COUNT(*) AS order_count
            FROM orders
            GROUP BY user_id
            ORDER BY order_count DESC, user_id ASC
            LIMIT 10
            """;

        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            while (resultSet.next()) {
                System.out.println(
                    "user_id=" + resultSet.getLong("user_id")
                        + " orders=" + resultSet.getInt("order_count")
                );
            }
        }
    }
}
