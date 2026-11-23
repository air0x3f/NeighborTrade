package com.neighbortrade.infrastructure;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import java.nio.file.Path;
import java.nio.file.Files;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;

class ConfigTreeSecretTest {
    @TempDir Path directory;
    @Test void dotNamedSecretFilesBindToTheActualRuntimeProperties() throws Exception {
        Files.writeString(directory.resolve("spring.datasource.password"),"test-only-password");
        Files.writeString(directory.resolve("neighbortrade.jwt.secret"),"test-only-jwt-material");
        var environment=load();
        assertThat(environment.getProperty("spring.datasource.password")).isEqualTo("test-only-password");
        assertThat(environment.getProperty("neighbortrade.jwt.secret")).isEqualTo("test-only-jwt-material");
    }
    @Test void mountedSecretFileWithTrailingNewlineIsTrimmedByTheConfigTreeLoader() throws Exception {
        Files.writeString(directory.resolve("spring.datasource.password"),"test-only-password\n");
        assertThat(load().getProperty("spring.datasource.password")).isEqualTo("test-only-password");
    }
    private StandardEnvironment load() {
        var environment=new StandardEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource("local-secret-import",Map.of("spring.config.import","configtree:"+directory.toAbsolutePath().toString().replace('\\','/')+"/")));
        ConfigDataEnvironmentPostProcessor.applyTo(environment);return environment;
    }
}
