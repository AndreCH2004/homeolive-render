package com.homeolive.config;

import com.homeolive.acceso.AccesoInterceptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.web.WebProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.CacheControl;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.resource.VersionResourceResolver;

import java.time.Duration;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final ObjectProvider<JdbcTemplate> jdbc;
    private final WebProperties web;

    public WebConfig(ObjectProvider<JdbcTemplate> jdbc, WebProperties web) {
        this.jdbc = jdbc;
        this.web = web;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new AccesoInterceptor(jdbc::getObject))
                .addPathPatterns("/**");
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registrarVersionados(registry, "css");
        registrarVersionados(registry, "js");
        registry.addResourceHandler("/img/**").addResourceLocations("classpath:/static/img/")
                .setCacheControl(CacheControl.maxAge(Duration.ofDays(7)).cachePublic());
    }

    private void registrarVersionados(ResourceHandlerRegistry registry, String carpeta) {
        registry.addResourceHandler("/" + carpeta + "/**")
                .addResourceLocations("classpath:/static/" + carpeta + "/")
                .setCacheControl(web.getResources().getCache().getCachecontrol().toHttpCacheControl())
                .resourceChain(true)
                .addResolver(new VersionResourceResolver().addContentVersionStrategy("/**"));
    }
}
