package uz.bekzod.moneytransfer;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

@SpringBootTest(properties = "spring.flyway.locations=classpath:db/migration,classpath:db/testdata")
@Import(TestcontainersConfiguration.class)
class TestDataMigrationTests {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Test
    void should_loadUsersAndTransfers_when_testDataLocationIsEnabled() {
        assertThat(count("users")).isEqualTo(3);
        assertThat(count("transfers")).isEqualTo(4);
    }

    @Test
    void should_matchDocumentedPassword_when_testUserLogsIn() {
        assertThat(jdbcTemplate.queryForList("SELECT password_hash FROM users", String.class))
                .allMatch(hash -> passwordEncoder.matches("password123", hash));
    }

    private long count(String table) {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }
}
