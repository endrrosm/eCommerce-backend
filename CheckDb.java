import java.sql.*;
public class CheckDb {
  public static void main(String[] args) throws Exception {
    try (Connection c = DriverManager.getConnection("jdbc:mysql://localhost:3306/ecommercedata", "root", "")) {
      for (String table : new String[]{"users", "products", "orders"}) {
        try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM " + table)) {
          rs.next();
          System.out.println(table + ":" + rs.getInt(1));
        }
      }
    }
  }
}
