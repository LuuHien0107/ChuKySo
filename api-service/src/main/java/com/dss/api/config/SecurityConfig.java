package com.dss.api.config;

import com.dss.api.security.GatewayUserFilter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

/**
 * Lớp cấu hình an ninh Spring Security cho API Service.
 * Cho phép thiết lập các chính sách bảo mật, các endpoint công khai/riêng tư, cấu hình cơ chế băm mật khẩu,
 * và đăng ký filter GatewayUserFilter vào chuỗi lọc bảo mật mặc định.
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    // Bộ lọc tùy chỉnh để lấy định danh người dùng từ Header của Gateway gửi xuống
    private final GatewayUserFilter gatewayUserFilter;

    public SecurityConfig(GatewayUserFilter gatewayUserFilter) {
        this.gatewayUserFilter = gatewayUserFilter;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                // Tắt CSRF (Cross-Site Request Forgery) vì hệ thống sử dụng Stateless REST API với JWT
                .csrf(AbstractHttpConfigurer::disable)
                
                // Thiết lập cơ chế lưu session là STATELESS (Không lưu session trên server, mọi request đều độc lập)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                
                // Trả về HTTP 401 Unauthorized nếu có yêu cầu truy cập trái phép
                .exceptionHandling(e -> e.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                
                // Phân quyền cho các Endpoint:
                .authorizeHttpRequests(auth -> auth
                        // Cho phép truy cập tự do vào các tài nguyên Auth (Đăng ký, Đăng nhập)
                        .requestMatchers("/api/auth/**").permitAll()
                        // Cho phép truy cập Actuator để giám sát ứng dụng (ELK, Prometheus...)
                        .requestMatchers("/actuator/**").permitAll()
                        // Chỉ cho phép người dùng có Role ADMIN truy cập vào các API bắt đầu bằng /api/admin/
                        .requestMatchers("/api/admin/**").hasRole("ADMIN")
                        // Các API còn lại bắt buộc phải được xác thực trước khi truy cập
                        .anyRequest().authenticated())
                
                // Đăng ký bộ lọc gatewayUserFilter chạy trước bộ lọc UsernamePasswordAuthenticationFilter mặc định
                .addFilterBefore(gatewayUserFilter, UsernamePasswordAuthenticationFilter.class);
                
        return http.build();
    }

    /**
     * Định nghĩa bean mã hóa mật khẩu sử dụng giải thuật băm mạnh BCrypt
     */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
