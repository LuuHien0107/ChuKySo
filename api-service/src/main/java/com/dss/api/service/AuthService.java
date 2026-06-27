package com.dss.api.service;

import com.dss.api.dto.LoginRequest;
import com.dss.api.dto.RegisterRequest;
import com.dss.api.model.Certificate;
import com.dss.api.model.Role;
import com.dss.api.model.User;
import com.dss.api.repository.CertificateRepository;
import com.dss.api.repository.UserRepository;
import com.dss.api.util.CertificateHelper;
import com.dss.api.util.CryptoUtils;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

/**
 * Dịch vụ xử lý đăng ký, đăng nhập và cấp phát chứng thư mật mã cho người dùng.
 * Quản lý toàn bộ vòng đời thiết lập khóa của người dùng trong hệ thống chữ ký số.
 */
@Service
public class AuthService {

    private final UserRepository userRepository;
    private final CertificateRepository certificateRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final CacheService cacheService;

    public AuthService(UserRepository userRepository, CertificateRepository certificateRepository,
            PasswordEncoder passwordEncoder, JwtService jwtService, CacheService cacheService) {
        this.userRepository = userRepository;
        this.certificateRepository = certificateRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.cacheService = cacheService;
    }

    /**
     * Phương thức đăng ký tài khoản mới: Tạo thông tin người dùng, sinh cặp khóa mật mã (RSA),
     * sinh mã PIN và mã hóa khóa bí mật để lưu vào DB MongoDB.
     *
     * @param request chứa username, email, mật khẩu người dùng
     * @return Map chứa userId, username, mã PIN công bố duy nhất một lần
     */
    public Map<String, Object> register(RegisterRequest request) {
        // 1. Kiểm tra sự tồn tại của tên đăng nhập và email trong Database
        if (userRepository.existsByUsername(request.getUsername())) {
            throw new IllegalArgumentException("Username already exists");
        }
        if (userRepository.existsByEmail(request.getEmail())) {
            throw new IllegalArgumentException("Email already exists");
        }

        // 2. Tạo thực thể User mới, băm mật khẩu bằng BCrypt
        User user = new User();
        user.setUsername(request.getUsername());
        user.setEmail(request.getEmail());
        user.setPasswordHash(passwordEncoder.encode(request.getPassword()));
        user.setRole(Role.USER);
        user.setLocked(false);
        user.setCreatedAt(Instant.now());
        user = userRepository.save(user);

        // 3. Chuẩn bị sinh khóa chữ ký điện tử
        String pin = CryptoUtils.generatePin(); // Sinh mã PIN 6 số ngẫu nhiên
        byte[] salt = CryptoUtils.generateSalt(); // Sinh chuỗi salt ngẫu nhiên 16 byte
        byte[] privateKeyBytes = null; // Biến tạm lưu trữ khóa Private Key dạng thô trong RAM

        try {
            // Khởi tạo bộ sinh cặp khóa RSA độ dài 2048-bit
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            KeyPair keyPair = generator.generateKeyPair();

            // Lấy dữ liệu mảng byte của Private Key thô (định dạng mã hóa PKCS#8)
            privateKeyBytes = keyPair.getPrivate().getEncoded();
            
            // Thực hiện mã hóa khóa bí mật Private Key bằng cách kết hợp PIN + salt qua PBKDF2 và AES-256-GCM
            String encryptedPrivateKey = CryptoUtils.encryptPrivateKey(privateKeyBytes, pin, salt);
            
            // Tạo chứng chỉ số công khai tự ký (X.509) chứa Public Key của người dùng
            String publicKeyBase64 = CertificateHelper.createSelfSignedCertificateBase64(keyPair, user.getUsername());

            // 4. Khởi tạo thực thể chứng chỉ để ghi nhận thông tin xuống database MongoDB
            Certificate certificate = new Certificate();
            certificate.setUserId(user.getId());
            certificate.setPublicKey(publicKeyBase64); // Public key lưu công khai dạng Base64
            certificate.setEncryptedPrivateKey(encryptedPrivateKey); // Private Key lưu ở dạng đã mã hóa
            certificate.setSalt(Base64.getEncoder().encodeToString(salt)); // Lưu salt làm cơ sở tạo lại khóa AES sau này
            certificate.setAlgorithm("RSA-2048");
            certificate.setCreatedAt(Instant.now());
            certificate.setStatus("ACTIVE"); // Trạng thái chứng chỉ đang hoạt động
            certificateRepository.save(certificate);

            // 5. Cache chứng chỉ người dùng lên Redis với TTL 30 phút để tăng tốc độ truy vấn
            cacheService.cacheCertificate(user.getId(), publicKeyBase64, "RSA-2048", Duration.ofMinutes(30));

            // Trả về thông tin đăng ký thành công kèm mã PIN (Chỉ trả về 1 lần duy nhất này)
            Map<String, Object> response = new HashMap<>();
            response.put("userId", user.getId());
            response.put("username", user.getUsername());
            response.put("pin", pin);
            response.put("message", "Đăng ký thành công, giữ PIN an toàn");
            return response;
        } catch (Exception e) {
            throw new RuntimeException("Registration failed", e);
        } finally {
            // Cơ chế bảo mật bộ nhớ RAM (Zeroization):
            // Ghi đè toàn bộ mảng byte privateKeyBytes bằng 0 để triệt tiêu nguy cơ bị tấn công Dump RAM
            CryptoUtils.zeroize(privateKeyBytes);
        }
    }

    /**
     * Phương thức đăng nhập tài khoản: Kiểm tra mật khẩu, kiểm tra khóa tài khoản,
     * sinh JWT Token phiên làm việc gửi về client.
     */
    public Map<String, Object> login(LoginRequest request) {
        // 1. Kiểm tra sự tồn tại của tên đăng nhập
        User user = userRepository.findByUsername(request.getUsername())
                .orElseThrow(() -> new IllegalArgumentException("Invalid credentials"));

        // 2. So sánh mật khẩu đầu vào với password hash đã lưu
        if (!passwordEncoder.matches(request.getPassword(), user.getPasswordHash())) {
            throw new IllegalArgumentException("Invalid credentials");
        }
        
        // 3. Đảm bảo tài khoản không ở trạng thái bị khóa
        if (user.isLocked()) {
            throw new IllegalStateException("Tài khoản đã bị khóa. Liên hệ quản trị viên.");
        }

        Role role = user.getRole() != null ? user.getRole() : Role.USER;
        
        // 4. Sinh mã token JWT bảo mật gửi về client
        String token = jwtService.generateToken(user.getId(), user.getUsername(), role.name());
        
        Map<String, Object> response = new HashMap<>();
        response.put("token", token);
        response.put("userId", user.getId());
        response.put("username", user.getUsername());
        response.put("role", role.name());
        return response;
    }
}
