import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;

public class DatabaseSnapshot {
    public static void main(String[] args) throws Exception {
        Class.forName("com.mysql.cj.jdbc.Driver");

        try (Connection connection = DriverManager.getConnection(
            "jdbc:mysql://localhost:3306/ecommercedata?createDatabaseIfNotExist=true",
            "root",
            ""
        )) {
            printValue(connection, "subcategories", "select count(*) from categories where parent_id is not null");
            printValue(connection, "root_categories", "select count(*) from categories where parent_id is null");
            printValue(connection, "stores", "select count(*) from stores");
            printValue(connection, "corporate_users", "select count(*) from users where role_type = 'CORPORATE'");
            printValue(connection, "individual_users", "select count(*) from users where role_type = 'INDIVIDUAL'");
            printValue(connection, "products_with_root_category",
                "select count(*) from products p join categories c on c.id = p.category_id where c.parent_id is null");
            printValue(connection, "products_with_subcategory",
                "select count(*) from products p join categories c on c.id = p.category_id where c.parent_id is not null");
            printValue(connection, "distinct_product_stores", "select count(distinct store_id) from products");
            printValue(connection, "distinct_order_item_stores", "select count(distinct store_id) from order_items");
            printValue(connection, "orders_with_missing_user",
                "select count(*) from orders o left join users u on u.id = o.user_id where o.user_id is not null and u.id is null");
            printValue(connection, "reviews_with_missing_user",
                "select count(*) from reviews r left join users u on u.id = r.user_id where r.user_id is not null and u.id is null");
        }
    }

    private static void printValue(Connection connection, String label, String sql) throws Exception {
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            resultSet.next();
            System.out.println(label + "=" + resultSet.getLong(1));
        }
    }
}
