package com.liveauctions.api;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import org.springframework.test.context.DynamicPropertyRegistrar;

@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

	@Bean
	@ServiceConnection
	PostgreSQLContainer postgresContainer() {
		return new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));
	}

		/** Signing key for the tests only; real environments read APP_JWT_SECRET. */
	@Bean
	DynamicPropertyRegistrar jwtSecret() {
		return registry -> registry.add("app.jwt.secret",
				() -> "dGVzdC1vbmx5LWp3dC1zZWNyZXQtZm9yLWxpdmUtYXVjdGlvbnMtYXBp");
	}

}