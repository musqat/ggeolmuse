package db.migration;

import com.muscat.commonlib.util.Hashes;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

// 인증 · 재설정 토큰 칸을 원문 대신 SHA-256(소문자 hex)으로(이미 보낸 메일의 링크는 원문을 해시해 찾음, H2 · Postgres 공통)
public class V15__Hash_Verification_Tokens extends BaseJavaMigration {

  private static final List<String> TABLES = List.of("email_verification_tokens", "password_reset_tokens");

  @Override
  public void migrate(Context context) throws SQLException {
    Connection connection = context.getConnection();
    for (String table : TABLES) {
      Map<Long, String> tokens = new LinkedHashMap<>();
      try (Statement select = connection.createStatement();
           ResultSet rs = select.executeQuery("SELECT id, token FROM " + table)) {
        while (rs.next()) {
          tokens.put(rs.getLong(1), rs.getString(2));
        }
      }
      try (PreparedStatement update = connection.prepareStatement("UPDATE " + table + " SET token = ? WHERE id = ?")) {
        for (Map.Entry<Long, String> row : tokens.entrySet()) {
          update.setString(1, Hashes.sha256Hex(row.getValue()));
          update.setLong(2, row.getKey());
          update.addBatch();
        }
        update.executeBatch();
      }
    }
  }
}
