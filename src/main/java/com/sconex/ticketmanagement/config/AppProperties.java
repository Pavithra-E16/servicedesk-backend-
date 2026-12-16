package com.sconex.ticketmanagement.config;

import java.time.Duration;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;

@ConfigurationProperties("app")
public record AppProperties(Security security, Bootstrap bootstrap, Attachments attachments, Report report) {

    public record Security(String jwtSecret, Duration accessTokenTtl, Duration refreshTokenTtl,
            int maxFailedLogins, Duration lockDuration, List<String> allowedOrigins) {
    }

    public record Bootstrap(String adminUsername, String adminEmail, String adminPassword) {
    }

    public record Attachments(String storageDir, DataSize maxSize, List<String> allowedExtensions) {
    }

    public record Report(int maxExportRows) {
    }
}
