package com.dss.gateway.filter;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.GatewayFilter;
import org.springframework.cloud.gateway.filter.factory.AbstractGatewayFilterFactory;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Lớp Bộ lọc API Gateway chịu trách nhiệm xác thực và giải mã mã JWT Token của mọi yêu cầu đi vào hệ thống.
 * Kế thừa từ AbstractGatewayFilterFactory để định nghĩa một Filter tùy chỉnh mang tên JwtAuth.
 */
@Component
public class JwtAuthGatewayFilterFactory extends AbstractGatewayFilterFactory<JwtAuthGatewayFilterFactory.Config> {

    // Danh sách các endpoint công khai không yêu cầu xác thực JWT (Đăng ký & Đăng nhập)
    private static final List<String> PUBLIC_PATHS = List.of("/api/auth/register", "/api/auth/login");

    // Khóa bí mật dùng để ký và giải mã JWT token (giữ bí mật tuyệt đối)
    private final SecretKey secretKey;

    public JwtAuthGatewayFilterFactory(@Value("${jwt.secret}") String secret) {
        super(Config.class);
        // Chuyển đổi chuỗi secret cấu hình từ file application.yml thành một SecretKey hợp lệ cho thuật toán HMAC
        this.secretKey = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
    }

    @Override
    public GatewayFilter apply(Config config) {
        return (exchange, chain) -> {
            // Lấy đường dẫn URI hiện tại của request
            String path = exchange.getRequest().getURI().getPath();
            
            // Nếu thuộc danh sách các đường dẫn công khai, cho phép đi qua ngay lập tức không cần check JWT
            if (PUBLIC_PATHS.stream().anyMatch(path::startsWith)) {
                return chain.filter(exchange);
            }

            // Lấy Header Authorization từ Request gửi lên
            String authHeader = exchange.getRequest().getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
            
            // Kiểm tra xem header có tồn tại và bắt đầu bằng tiền tố "Bearer " hay không
            if (authHeader == null || !authHeader.startsWith("Bearer ")) {
                return unauthorized(exchange); // Trả về lỗi 401 Unauthorized nếu thiếu token hợp lệ
            }

            // Trích xuất mã Token bằng cách cắt bỏ tiền tố "Bearer " (7 ký tự đầu)
            String token = authHeader.substring(7);
            try {
                // Giải mã và xác minh JWT Token bằng khóa secretKey
                Claims claims = Jwts.parser()
                        .verifyWith(secretKey)
                        .build()
                        .parseSignedClaims(token)
                        .getPayload();
                
                // Lấy vai trò (Role) của người dùng từ Claims
                String role = claims.get("role", String.class);
                if (role == null || role.isBlank()) {
                    role = "USER"; // Mặc định là quyền USER
                }
                String finalRole = role;
                
                // Cơ chế Mutate Request:
                // Tạo một bản sao Request mới, thêm Header định danh X-User-Id và X-User-Role
                // Đồng thời xóa Header Authorization gốc để bảo mật thông tin mã JWT ở phía sau Gateway
                ServerWebExchange mutated = exchange.mutate()
                        .request(r -> r.header("X-User-Id", claims.getSubject())
                                .header("X-User-Role", finalRole)
                                .headers(h -> h.remove(HttpHeaders.AUTHORIZATION)))
                        .build();
                
                // Tiếp tục chuyển tiếp yêu cầu đã biến đổi đến các service nội bộ (api-service)
                return chain.filter(mutated);
            } catch (Exception e) {
                // Nếu quá trình giải mã token xảy ra lỗi (hết hạn, sai chữ ký, format sai), trả về 401
                return unauthorized(exchange);
            }
        };
    }

    /**
     * Hàm phụ trợ trả về mã lỗi HTTP 401 Unauthorized dưới dạng JSON khi xác thực token thất bại
     */
    private Mono<Void> unauthorized(ServerWebExchange exchange) {
        exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
        exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
        byte[] body = "{\"error\":\"Unauthorized\"}".getBytes(StandardCharsets.UTF_8);
        DataBuffer buffer = exchange.getResponse().bufferFactory().wrap(body);
        return exchange.getResponse().writeWith(Mono.just(buffer));
    }

    public static class Config {
    }
}
