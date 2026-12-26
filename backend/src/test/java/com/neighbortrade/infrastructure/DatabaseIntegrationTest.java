package com.neighbortrade.infrastructure;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

@SpringBootTest
@ActiveProfiles("test")
class DatabaseIntegrationTest {

    @Autowired
    private DataSource dataSource;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private Environment environment;

    @Test
    void jpaIsConfiguredToValidateTheExistingSchema() {
        assertThat(environment.getProperty("spring.jpa.hibernate.ddl-auto")).isEqualTo("validate");
    }

    @Test
    void pooledConnectionsUseUtcForDatetimeDefaults() {
        assertThat(jdbcTemplate.queryForObject("SELECT @@session.time_zone", String.class)).isEqualTo("+00:00");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT TIMESTAMPDIFF(SECOND, UTC_TIMESTAMP(3), CURRENT_TIMESTAMP(3))", Integer.class)).isZero();
    }

    @Test
    void dataSourceConnectsToMysql84WithTheApplicationAccount() throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            assertThat(connection.isValid(2)).isTrue();
            assertThat(connection.getMetaData().getDatabaseProductName()).isEqualTo("MySQL");
            assertThat(connection.getMetaData().getDatabaseProductVersion()).startsWith("8.4");
        }
        assertThat(jdbcTemplate.queryForObject("SELECT 1", Integer.class)).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("SELECT CURRENT_USER()", String.class))
                .startsWith("neighbortrade_app@");
    }

    @Test
    @Transactional
    void applicationAccountCanDmlButCannotDdl() {
        long id = 999001L;
        jdbcTemplate.update("DELETE FROM categories WHERE id = ?", id);
        jdbcTemplate.update("""
                INSERT INTO categories
                    (id, parent_id, category_code, name, description, sort_order, is_active)
                VALUES (?, NULL, ?, ?, NULL, ?, 1)
                """, id, "permission-probe-999001", "Permission Probe", 999);

        assertThat(jdbcTemplate.queryForObject(
                "SELECT name FROM categories WHERE id = ?", String.class, id))
                .isEqualTo("Permission Probe");

        jdbcTemplate.update("UPDATE categories SET name = ? WHERE id = ?", "Permission Probe Updated", id);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT name FROM categories WHERE id = ?", String.class, id))
                .isEqualTo("Permission Probe Updated");

        jdbcTemplate.update("DELETE FROM categories WHERE id = ?", id);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM categories WHERE id = ?", Integer.class, id)).isZero();

        Throwable createFailure = catchThrowable(() -> jdbcTemplate.execute(
                "CREATE TABLE __neighbortrade_permission_probe (id INT)"));
        assertThat(createFailure).isInstanceOf(DataAccessException.class);
        assertThat(rootMessage(createFailure)).contains("CREATE command denied");

        Throwable dropFailure = catchThrowable(() -> jdbcTemplate.execute(
                "DROP TABLE IF EXISTS __neighbortrade_permission_probe"));
        assertThat(dropFailure).isInstanceOf(DataAccessException.class);
        assertThat(rootMessage(dropFailure)).contains("DROP command denied");

        Throwable historyFailure = catchThrowable(() -> jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history", Integer.class));
        assertThat(historyFailure).isInstanceOf(DataAccessException.class);
        assertThat(rootMessage(historyFailure)).contains("SELECT command denied");
    }

    private static String rootMessage(Throwable throwable) {
        Throwable current = throwable;
        while (current.getCause() != null) {
            current = current.getCause();
        }
        return current.getMessage() == null ? "" : current.getMessage();
    }

    @Test
    void schemaHasTheVerifiedApplicationTables() {
        Integer tables = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM information_schema.tables
                WHERE table_schema = DATABASE()
                  AND table_name <> 'flyway_schema_history'
                """, Integer.class);
        Integer primaryKeys = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM information_schema.table_constraints c
                JOIN information_schema.tables t
                  ON t.table_schema = c.table_schema AND t.table_name = c.table_name
                WHERE c.constraint_schema = DATABASE()
                  AND c.constraint_type = 'PRIMARY KEY'
                  AND t.table_name <> 'flyway_schema_history'
                """, Integer.class);
        Integer foreignKeys = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM information_schema.referential_constraints
                WHERE constraint_schema = DATABASE()
                """, Integer.class);
        Integer checks = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM information_schema.table_constraints c
                JOIN information_schema.tables t
                  ON t.table_schema = c.table_schema AND t.table_name = c.table_name
                WHERE c.constraint_schema = DATABASE()
                  AND c.constraint_type = 'CHECK'
                  AND t.table_name <> 'flyway_schema_history'
                """, Integer.class);
        Integer generatedColumns = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM information_schema.columns
                WHERE table_schema = DATABASE()
                  AND generation_expression <> ''
                """, Integer.class);

        assertThat(tables).isEqualTo(102);
        assertThat(primaryKeys).isEqualTo(102);
        assertThat(foreignKeys).isEqualTo(220);
        assertThat(checks).isEqualTo(274);
        assertThat(generatedColumns).isEqualTo(17);
    }

    @Test
    void compositeForeignKeyAndUniqueKeyHaveExpectedColumnsAndOrder() {
        String fkColumns = jdbcTemplate.queryForObject("""
                SELECT GROUP_CONCAT(column_name ORDER BY ordinal_position)
                FROM information_schema.key_column_usage
                WHERE table_schema = DATABASE()
                  AND constraint_name = 'fk_punishment_action_logs_suspension'
                """, String.class);
        String referencedColumns = jdbcTemplate.queryForObject("""
                SELECT GROUP_CONCAT(referenced_column_name ORDER BY ordinal_position)
                FROM information_schema.key_column_usage
                WHERE table_schema = DATABASE()
                  AND constraint_name = 'fk_punishment_action_logs_suspension'
                """, String.class);
        String referencedTable = jdbcTemplate.queryForObject("""
                SELECT referenced_table_name
                FROM information_schema.referential_constraints
                WHERE constraint_schema = DATABASE()
                  AND constraint_name = 'fk_punishment_action_logs_suspension'
                """, String.class);
        String uniqueKeyColumns = jdbcTemplate.queryForObject("""
                SELECT GROUP_CONCAT(column_name ORDER BY seq_in_index)
                FROM information_schema.statistics
                WHERE table_schema = DATABASE()
                  AND table_name = 'punishment_suspension_requests'
                  AND index_name = 'uk_punishment_suspension_id_punishment'
                """, String.class);

        assertThat(fkColumns).isEqualTo("suspension_request_id,punishment_id");
        assertThat(referencedColumns).isEqualTo("id,punishment_id");
        assertThat(referencedTable).isEqualTo("punishment_suspension_requests");
        assertThat(uniqueKeyColumns).isEqualTo("id,punishment_id");
    }
}
