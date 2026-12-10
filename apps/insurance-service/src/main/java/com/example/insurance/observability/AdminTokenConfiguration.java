package com.example.insurance.observability;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Protects every operator endpoint (/admin and /admin/**) with AdminTokenInterceptor. */
@Configuration
public class AdminTokenConfiguration implements WebMvcConfigurer {

    private final String token;

    public AdminTokenConfiguration(@Value("${app.admin.token:}") String token) {
        this.token = token;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new AdminTokenInterceptor(token)).addPathPatterns("/admin", "/admin/**");
    }
}
