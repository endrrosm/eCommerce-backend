import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;

public class DbPasswordReset {
    public static void main(String[] args) throws Exception {
        String url = "jdbc:mysql://localhost:3306/ecommercedata?createDatabaseIfNotExist=true";
        String username = "root";
        String password = "";

        String sql = """
                UPDATE users
                SET password_hash = SHA2(SUBSTRING_INDEX(email, '@', 1), 256)
                WHERE email IS NOT NULL
                  AND email <> ''
                """;

        try (Connection connection = DriverManager.getConnection(url, username, password);
             PreparedStatement statement = connection.prepareStatement(sql)) {
            int updatedRows = statement.executeUpdate();
            System.out.println("Updated user passwords: " + updatedRows);
        }
    }
}
