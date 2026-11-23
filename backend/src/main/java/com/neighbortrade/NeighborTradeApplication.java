package com.neighbortrade;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

// This skeleton has no user store or authentication flow. Excluding the default
// UserDetailsService auto-config prevents Spring Boot from printing a generated
// development password that could be mistaken for a real credential.
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
@ConfigurationPropertiesScan
public class NeighborTradeApplication {

    public static void main(String[] args) {
        SpringApplication.run(NeighborTradeApplication.class, args);
    }
}