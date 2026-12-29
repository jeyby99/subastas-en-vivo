package com.liveauctions.api.shared.web;

import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Origins allowed to call /api from a browser: the web app, the Android app (Capacitor)
 * and the desktop app (Electron). Each environment sets its own list.
 */
@Configuration
class CorsConfiguration implements WebMvcConfigurer {

    private final List<String> allowedOrigins;

    CorsConfiguration(@Value("${app.cors.allowed-origins}") List<String> allowedOrigins) {
        this.allowedOrigins = allowedOrigins;
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/**")
                .allowedOrigins(allowedOrigins.toArray(String[]::new))
                .allowedMethods("GET", "POST", "OPTIONS")
                .allowedHeaders("Authorization", "Content-Type", "Idempotency-Key")
                .exposedHeaders("Location", "Retry-After")
                .allowCredentials(false)
                .maxAge(3600);
    }
}