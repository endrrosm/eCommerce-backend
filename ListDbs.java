import java.sql.*;
public class ListDbs {
  public static void main(String[] args) throws Exception {
    try (Connection c = DriverManager.getConnection("jdbc:mysql://localhost:3306/?createDatabaseIfNotExist=true", "root", "")) {
      ResultSet rs = c.getMetaData().getCatalogs();
      while (rs.next()) {
        System.out.println(rs.getString(1));
      }
    }
  }
}
