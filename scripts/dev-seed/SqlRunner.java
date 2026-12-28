import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.HashMap;
import java.util.Map;

/**
 * Dev helper: runs one SQL file against the DB configured by DB_HOST/DB_PORT/DB_NAME/DB_USER/DB_PASSWORD
 * (environment first, then .env). Launched by the Gradle task seedTestStudentLives.
 * Usage: SqlRunner <file.sql>
 */
public class SqlRunner {
    public static void main(String[] args) throws Exception {
        Map<String, String> cfg = new HashMap<>();
        Path env = Path.of(".env");
        if (Files.exists(env)) {
            for (String line : Files.readAllLines(env)) {
                String t = line.trim();
                if (t.isEmpty() || t.startsWith("#") || !t.contains("=")) continue;
                String v = t.substring(t.indexOf('=') + 1).trim();
                if (v.length() > 1 && v.startsWith("\"") && v.endsWith("\"")) v = v.substring(1, v.length() - 1);
                cfg.put(t.substring(0, t.indexOf('=')).trim(), v);
            }
        }
        for (String k : new String[] {"DB_HOST", "DB_PORT", "DB_NAME", "DB_USER", "DB_PASSWORD"}) {
            if (System.getenv(k) != null) cfg.put(k, System.getenv(k));
        }
        String url = "jdbc:postgresql://" + cfg.getOrDefault("DB_HOST", "localhost") + ":"
                + cfg.getOrDefault("DB_PORT", "5432") + "/" + cfg.getOrDefault("DB_NAME", "jana");
        String sql = Files.readString(Path.of(args[0]));
        try (Connection c = DriverManager.getConnection(url, cfg.get("DB_USER"), cfg.get("DB_PASSWORD"));
             Statement s = c.createStatement()) {
            s.execute(sql);
            System.out.println("Executed " + args[0] + " on " + url);
        }
    }
}
