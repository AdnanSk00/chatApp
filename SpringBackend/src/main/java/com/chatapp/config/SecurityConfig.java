package com.chatapp.config;

import com.chatapp.security.JwtAuthenticationFilter;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

@Configuration
public class SecurityConfig {

    private static final Logger LOGGER = LoggerFactory.getLogger(SecurityConfig.class);

    private final JwtAuthenticationFilter jwtAuthenticationFilter;
    private final ObjectMapper objectMapper;

    public SecurityConfig(JwtAuthenticationFilter jwtAuthenticationFilter, ObjectMapper objectMapper) {
        this.jwtAuthenticationFilter = jwtAuthenticationFilter;
        this.objectMapper = objectMapper;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(10);
    }

    @Bean
    public FilterRegistrationBean<JwtAuthenticationFilter> jwtAuthenticationFilterRegistration() {
        FilterRegistrationBean<JwtAuthenticationFilter> registration = new FilterRegistrationBean<>();
        registration.setFilter(jwtAuthenticationFilter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource(
            @Value("${app.client-url}") String clientUrl) {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(List.of(clientUrl));
        configuration.setAllowCredentials(true);
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "OPTIONS"));
        configuration.setAllowedHeaders(List.of("Content-Type"));

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", configuration);
        return source;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                .cors(Customizer.withDefaults())
                // The existing browser client sends an HttpOnly SameSite=Strict JWT cookie and has no CSRF-token flow.
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint((request, response, exception) -> {
                            Object message = request.getAttribute(JwtAuthenticationFilter.AUTH_ERROR_ATTRIBUTE);
                            Object status = request.getAttribute(JwtAuthenticationFilter.AUTH_STATUS_ATTRIBUTE);
                            Object reason = request.getAttribute(JwtAuthenticationFilter.AUTH_FAILURE_REASON_ATTRIBUTE);
                            if (message == null) {
                                message = "Unauthorized: No token provided";
                            }
                            String safeReason = reason instanceof String value
                                    ? value
                                    : JwtAuthenticationFilter.SECURITY_CONTEXT_NOT_POPULATED;
                            LOGGER.warn(
                                    "Request authentication rejected: reason={}, method={}, path={}",
                                    safeReason,
                                    request.getMethod(),
                                    request.getRequestURI());
                            int statusCode = status instanceof Integer value
                                    ? value
                                    : HttpServletResponse.SC_UNAUTHORIZED;
                            writeJson(response, statusCode, Map.of("message", message.toString()));
                        })
                        .accessDeniedHandler((request, response, exception) ->
                                writeJson(response, 403, Map.of("message", "Forbidden"))))
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers(
                                "/api/auth/test",
                                "/api/auth/signup",
                                "/api/auth/login",
                                "/api/auth/logout").permitAll()
                        .requestMatchers(
                                "/api/auth/check",
                                "/api/auth/update-profile",
                                "/api/messages/contacts",
                                "/api/messages/chats",
                                "/api/messages/**").authenticated()
                        .requestMatchers(HttpMethod.GET, "/api/users/archived/me").authenticated()
                        .requestMatchers(
                                HttpMethod.POST,
                                "/api/users/*/archive",
                                "/api/users/*/unarchive").authenticated()
                        .requestMatchers("/ws").authenticated()
                        .anyRequest().denyAll())
                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
                // After CORS and authorization: 413 responses keep CORS headers, public login/signup remain protected,
                // and unauthorized requests to protected endpoints are rejected before their bodies are read.
                .addFilterAfter(new RequestBodySizeLimitFilter(objectMapper), AuthorizationFilter.class);
        return http.build();
    }

    private void writeJson(
            jakarta.servlet.http.HttpServletResponse response,
            int status,
            Map<String, String> body) throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getOutputStream(), body);
    }
}
