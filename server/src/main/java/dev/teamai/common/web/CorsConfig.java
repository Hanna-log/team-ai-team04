package dev.teamai.common.web;

import java.util.Arrays;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** 로컬 웹 개발 서버(Vite 등)에서 직접 호출할 수 있도록 허용된 출처만 CORS를 연다. */
@Configuration
class CorsConfig implements WebMvcConfigurer {

	private final String[] allowedOrigins;

	CorsConfig(@Value("${teamai.cors.allowed-origins:http://localhost:5173,http://127.0.0.1:5173}") String origins) {
		this.allowedOrigins = Arrays.stream(origins.split(","))
			.map(String::strip)
			.filter(s -> !s.isEmpty())
			.toArray(String[]::new);
	}

	@Override
	public void addCorsMappings(CorsRegistry registry) {
		registry.addMapping("/api/**")
			.allowedOrigins(allowedOrigins)
			.allowedMethods("GET", "POST", "PATCH", "OPTIONS")
			.allowedHeaders("Authorization", "Content-Type");
		registry.addMapping("/v1/**")
			.allowedOrigins(allowedOrigins)
			.allowedMethods("GET", "POST", "PATCH", "OPTIONS")
			.allowedHeaders("Authorization", "Content-Type");
	}

}
