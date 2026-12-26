package com.neighbortrade.infrastructure;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationState;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class FlywayMigrationTest {

    @Autowired
    private Flyway flyway;

    @Test
    void databaseIsAtVersionFourteenWithNoPendingMigrations() {
        MigrationInfo current = flyway.info().current();
        assertThat(current).isNotNull();
        assertThat(current.getVersion().getVersion()).isEqualTo("19");
        assertThat(flyway.info().pending()).isEmpty();

        MigrationInfo[] applied = flyway.info().applied();
        assertThat(applied).hasSize(19);
        assertThat(applied).allSatisfy(info -> {
            assertThat(info.getState()).isEqualTo(MigrationState.SUCCESS);
            assertThat(info.getInstalledBy()).isEqualTo("neighbortrade_migrator");
        });
    }

    @Test
    void appliedMigrationsHaveChecksums() {
        MigrationInfo[] applied = flyway.info().applied();

        assertThat(applied).hasSize(19);
        assertThat(applied).allSatisfy(info -> assertThat(info.getChecksum()).isNotNull());
        assertThat(applied[0].getScript()).isEqualTo("V1__create_user_and_role_tables.sql");
        assertThat(applied[18].getScript()).isEqualTo("V19__account_safety.sql");
        assertThat(applied[17].getScript()).isEqualTo("V18__operations.sql");
        assertThat(applied[16].getScript()).isEqualTo("V17__swap_matching.sql");
        assertThat(applied[15].getScript()).isEqualTo("V16__spaces_and_meet.sql");
        assertThat(applied[14].getScript()).isEqualTo("V15__delivery_and_history.sql");
        assertThat(applied[13].getScript()).isEqualTo("V14__negotiation_trading.sql");
        assertThat(applied[6].getScript()).isEqualTo("V7__initialize_base_data.sql");
    }
}
