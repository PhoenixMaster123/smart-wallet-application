package app;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The tables as Hibernate creates them. */
@SpringBootTest
@ActiveProfiles("test")
class SchemaTests {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    // An update of the application adds columns to existing tables, but it never changes a check
    @Test
    @DisplayName("No table lists the constants of an enum, so it accepts those that a later version adds")
    void whenTheTablesAreCreated_thenTheyCheckNoConstants() {
        List<String> checks = jdbcTemplate.queryForList(
                "select check_clause from information_schema.check_constraints where constraint_schema = schema()",
                String.class);

        assertThat(checks).isEmpty();
    }
}
