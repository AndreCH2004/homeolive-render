package com.homeolive.config;

import com.homeolive.acceso.AccesoInterceptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final ObjectProvider<JdbcTemplate> jdbc;

    public WebConfig(ObjectProvider<JdbcTemplate> jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new AccesoInterceptor(jdbc::getObject))
                .addPathPatterns("/**")
                .excludePathPatterns("/login", "/logout", "/error", "/recuperar-clave", "/recuperar-clave/codigo", "/recuperar-clave/nueva",
                        "/css/**", "/js/**", "/img/**", "/favicon.ico");
    }
}
