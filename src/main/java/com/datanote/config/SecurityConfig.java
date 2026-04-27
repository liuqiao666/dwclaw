package com.datanote.config;

import com.alibaba.fastjson.JSON;
import com.datanote.model.R;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.core.authority.AuthorityUtils;

import javax.servlet.http.HttpServletResponse;
import java.util.Objects;

/**
 * Spring Security 配置
 * <p>
 * 当 datanote.auth.password 为空时，放行所有请求（方便本地开发）；
 * 密码非空时，/api/** 需要认证，静态资源和 Swagger 等放行。
 */
@Configuration
@EnableWebSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    private final AuthProperties authProperties;
    private final AutoAuthWhenDisabledFilter autoAuthWhenDisabledFilter;

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public AuthenticationManager authenticationManager() {
        return authentication -> {
            if (!authProperties.isEnabled()) {
                throw new BadCredentialsException("认证未启用");
            }
            String username = authentication.getPrincipal() == null ? "" : String.valueOf(authentication.getPrincipal());
            String password = authentication.getCredentials() == null ? "" : String.valueOf(authentication.getCredentials());
            if (Objects.equals(username, authProperties.getUsername())
                    && Objects.equals(password, authProperties.getPassword())) {
                return new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(
                        username,
                        null,
                        AuthorityUtils.createAuthorityList("ROLE_ADMIN")
                );
            }
            throw new BadCredentialsException("用户名或密码错误");
        };
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        // 禁用 CSRF（SPA + Session 认证）
        http.csrf().disable();

        // CORS：委托给已有的 CorsFilter Bean
        http.cors();

        http.authorizeRequests()
                // 静态资源
                .antMatchers("/*.html", "/css/**", "/js/**", "/favicon.ico").permitAll()
                // Swagger / OpenAPI
                .antMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                // WebSocket
                .antMatchers("/ws/**").permitAll()
                // 认证接口
                .antMatchers("/api/auth/login", "/api/auth/status").permitAll()
                // 根路径重定向
                .antMatchers("/").permitAll()
                // 其他 API 需要认证
                .antMatchers("/api/**").authenticated()
                // 其他资源放行
                .anyRequest().permitAll();

        // 未认证时返回 JSON 401（不重定向到登录页）
        http.exceptionHandling()
                .authenticationEntryPoint((request, response, authException) -> {
                    response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                    response.setCharacterEncoding("UTF-8");
                    R<Object> result = R.fail(R.CODE_UNAUTHORIZED, "未登录或登录已过期");
                    response.getWriter().write(JSON.toJSONString(result));
                });

        // 启用 Session 管理（默认行为，显式声明确保清晰）
        http.sessionManagement();

        // 禁用默认登录表单和 HTTP Basic
        http.formLogin().disable();
        http.httpBasic().disable();
        http.addFilterBefore(autoAuthWhenDisabledFilter, AnonymousAuthenticationFilter.class);

        return http.build();
    }
}
