package com.neighbortrade;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
class NeighborTradeApplicationTests {

    @Test
    void contextLoads() {
        // Fails if Spring, the DataSource, Flyway or JPA validation cannot start.
    }
}