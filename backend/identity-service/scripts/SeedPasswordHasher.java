import com.ticketing.identity.config.SecurityConfig;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * Dev-only helper for seed-standard-dataset.ps1 (init-credentials). Uses the application's own
 * PasswordEncoder bean definition (Argon2id, approved parameters). Reads "email<TAB>group" lines
 * (group = USER | ORGANIZER | ADMIN) from stdin, takes passwords from SEED_<GROUP>_PASSWORD
 * environment variables, and writes one SQL UPDATE per line to stdout. Hashes are written only to
 * stdout for piping into psql; nothing else is printed.
 * Run: java -cp target/classes:<dependency classpath> SeedPasswordHasher.java
 */
public class SeedPasswordHasher {
    public static void main(String[] args) throws Exception {
        PasswordEncoder encoder = new SecurityConfig(null).passwordEncoder();
        java.util.Map<String, String> passwords = new java.util.HashMap<>();
        for (String g : new String[] {"USER", "ORGANIZER", "ADMIN"}) {
            String p = System.getenv("SEED_" + g + "_PASSWORD");
            if (p == null || p.isBlank()) { System.err.println("Missing SEED_" + g + "_PASSWORD"); System.exit(2); }
            passwords.put(g, p);
        }
        var in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        String line;
        while ((line = in.readLine()) != null) {
            if (line.isBlank()) continue;
            String[] f = line.split("\t");
            String hash = encoder.encode(passwords.get(f[1]));
            System.out.println("UPDATE users SET password_hash='" + hash + "', updated_at=now() WHERE lower(email)=lower('"
                    + f[0].replace("'", "''") + "');");
        }
    }
}
