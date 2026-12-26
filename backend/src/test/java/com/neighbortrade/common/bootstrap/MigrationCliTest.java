package com.neighbortrade.common.bootstrap;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class MigrationCliTest {
    @Test void allowsReopeningTheCurrentVolumeButNotFutureVersions() {
        assertThat(MigrationCli.allowedVersions().split(",")).hasSize(19)
                .contains("'17'","'18'","'19'").doesNotContain("'20'","'0'");
    }
    @Test void rejectsExistingMysql80AndOtherSchemasBeforeConnecting() {
        for(String url:new String[]{"jdbc:mysql://127.0.0.1:3306/neighbortrade_dev?x=1","jdbc:mysql://localhost:3306/neighbortrade_dev?x=1","jdbc:mysql://127.0.0.1:3308/neighbortrade_backend_test?x=1","jdbc:mysql://db:3306/another?x=1"})
            assertThatThrownBy(()->MigrationCli.validateTarget(url)).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void acceptsOnlyNamedIsolatedDevelopmentTargetsWithoutEmbeddedPasswords() {
        MigrationCli.validateTarget("jdbc:mysql://db:3306/neighbortrade_dev?serverTimezone=UTC");
        MigrationCli.validateTarget("jdbc:mysql://127.0.0.1:3308/neighbortrade_dev?serverTimezone=UTC");
        assertThatThrownBy(()->MigrationCli.validateTarget("jdbc:mysql://db:3306/neighbortrade_dev?password=bad")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->MigrationCli.validateTarget("jdbc:mysql://127.0.0.1:3308/neighbortrade_dev?port=3306")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->MigrationCli.validateTarget("jdbc:mysql://db:3306/neighbortrade_dev?%75ser=root")).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void rejectsUnscopedOrInjectedGrantStatementsBeforeTouchingAConnection() {
        assertThatThrownBy(()->MigrationCli.applyRuntimeGrants(null,"GRANT ALL ON *.* TO 'neighbortrade_app'@'%';","%"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->MigrationCli.applyRuntimeGrants(null,"GRANT SELECT, INSERT, UPDATE, DELETE ON neighbortrade_dev.`flyway_schema_history` TO 'neighbortrade_app'@'127.0.0.1';","%"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
