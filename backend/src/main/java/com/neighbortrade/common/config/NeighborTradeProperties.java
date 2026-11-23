package com.neighbortrade.common.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Small application-level settings that do not belong to Spring or the database.
 */
@ConfigurationProperties(prefix = "neighbortrade")
public class NeighborTradeProperties {

    private String apiVersion = "v1";

    public String getApiVersion() {
        return apiVersion;
    }

    public void setApiVersion(String apiVersion) {
        this.apiVersion = apiVersion;
    }
}