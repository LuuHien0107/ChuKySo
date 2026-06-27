package com.dss.api.security;

import com.dss.api.model.User;
import com.dss.api.repository.UserRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/**
 * Bộ lọc bảo mật của API Service chạy trên mỗi HTTP Request.
 * Bộ lọc này có nhiệm vụ tiếp nhận danh tính (User ID, Role) được chuyển giao từ API Gateway thông qua Header,
 * thực hiện kiểm tra trạng thái tài khoản và nạp vào ngữ cảnh bảo mật của Spring Security.
 */
@Component
public class GatewayUserFilter extends OncePerRequestFilter {

    // Các hằng số định nghĩa tên Header nhận từ API Gateway
    public static final String USER_ID_HEADER = "X-User-Id";
    public static final String USER_ROLE_HEADER = "X-User-Role";

    private final UserRepository userRepository;

    public GatewayUserFilter(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String path = request.getRequestURI();
        
        // Bỏ qua kiểm tra đối với các tài nguyên công khai như API Đăng ký/Đăng nhập và Actuator giám sát
        if (path.startsWith("/api/auth/") || path.startsWith("/actuator/")) {
            filterChain.doFilter(request, response);
            return;
        }

        // Đọc Header chứa User ID do API Gateway đính kèm sau khi xác thực JWT thành công
        String userId = request.getHeader(USER_ID_HEADER);
        if (userId == null || userId.isBlank()) {
            writeError(response, HttpServletResponse.SC_UNAUTHORIZED, "Unauthorized");
            return;
        }

        // Truy vấn cơ sở dữ liệu MongoDB xem người dùng có thực sự tồn tại hay không
        User user = userRepository.findById(userId).orElse(null);
        if (user == null) {
            writeError(response, HttpServletResponse.SC_UNAUTHORIZED, "Unauthorized");
            return;
        }
        
        // Kiểm tra xem tài khoản người dùng có bị quản trị viên khóa hay không
        if (user.isLocked()) {
            writeError(response, HttpServletResponse.SC_FORBIDDEN, "Tài khoản đã bị khóa");
            return;
        }

        // Đọc Header chứa vai trò người dùng (Role), mặc định là "USER" nếu rỗng
        String role = request.getHeader(USER_ROLE_HEADER);
        if (role == null || role.isBlank()) {
            role = user.getRole() != null ? user.getRole().name() : "USER";
        }

        // Thiết lập đối tượng Authentication trong Spring Security
        // UsernamePasswordAuthenticationToken ở đây đại diện cho phiên xác thực hợp lệ của người dùng hiện tại
        UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(
                userId, null, List.of(new SimpleGrantedAuthority("ROLE_" + role)));
        SecurityContextHolder.getContext().setAuthentication(auth);
        
        // Cho phép tiếp tục chuyển request đến Controller xử lý
        filterChain.doFilter(request, response);
    }

    /**
     * Ghi mã lỗi HTTP và nội dung JSON phản hồi khi bộ lọc phát hiện lỗi phân quyền
     */
    private void writeError(HttpServletResponse response, int status, String message) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json");
        response.getWriter().write("{\"error\":\"" + message + "\"}");
    }
}
