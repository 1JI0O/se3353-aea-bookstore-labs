package org.sjtu.se.bookstore.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.sjtu.se.bookstore.security.JwtAuthenticationFilter;
import org.sjtu.se.bookstore.security.JwtService;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

@Configuration
public class AuthenticationConfig {
    @Bean
    public FilterRegistrationBean<JwtAuthenticationFilter> jwtFilter(JwtService jwt, ObjectMapper mapper) {
        var registration = new FilterRegistrationBean<>(new JwtAuthenticationFilter(jwt, mapper));
        registration.addUrlPatterns("/api/*");
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
        return registration;
    }
}
