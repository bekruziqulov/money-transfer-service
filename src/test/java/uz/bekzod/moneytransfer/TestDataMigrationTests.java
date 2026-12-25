package uz.bekzod.moneytransfer;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest(properties = "spring.flyway.locations=classpath:db/migration,classpath:db/testdata")
@Import(TestcontainersConfiguration.class)
class TestDataMigrationTests {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void should_loadUsersAndTransfers_when_testDataLocationIsEnabled() {
        assertThat(count("users")).isEqualTo(3);
        assertThat(count("transfers")).isEqualTo(4);
    }

    private long count(String table) {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }
}
