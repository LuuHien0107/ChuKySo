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

    public Map<String, Object> register(RegisterRequest request) {
        if (userRepository.existsByUsername(request.getUsername())) {
            throw new IllegalArgumentException("Username already exists");
        }
        if (userRepository.existsByEmail(request.getEmail())) {
            throw new IllegalArgumentException("Email already exists");
        }

        User user = new User();
        user.setUsername(request.getUsername());
        user.setEmail(request.getEmail());
        user.setPasswordHash(passwordEncoder.encode(request.getPassword()));
        user.setRole(Role.USER);
        user.setLocked(false);
        user.setCreatedAt(Instant.now());
        user = userRepository.save(user);

        String pin = CryptoUtils.generatePin();
        byte[] salt = CryptoUtils.generateSalt();
        byte[] privateKeyBytes = null;

        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            KeyPair keyPair = generator.generateKeyPair();

            privateKeyBytes = keyPair.getPrivate().getEncoded();
            String encryptedPrivateKey = CryptoUtils.encryptPrivateKey(privateKeyBytes, pin, salt);
            String publicKeyBase64 = CertificateHelper.createSelfSignedCertificateBase64(keyPair, user.getUsername());

            Certificate certificate = new Certificate();
            certificate.setUserId(user.getId());
            certificate.setPublicKey(publicKeyBase64);
            certificate.setEncryptedPrivateKey(encryptedPrivateKey);
            certificate.setSalt(Base64.getEncoder().encodeToString(salt));
            certificate.setAlgorithm("RSA-2048");
            certificate.setCreatedAt(Instant.now());
            certificate.setStatus("ACTIVE");
            certificateRepository.save(certificate);

            cacheService.cacheCertificate(user.getId(), publicKeyBase64, "RSA-2048", Duration.ofMinutes(30));

            Map<String, Object> response = new HashMap<>();
            response.put("userId", user.getId());
            response.put("username", user.getUsername());
            response.put("pin", pin);
            response.put("message", "Đăng ký thành công, giữ PIN an toàn");
            return response;
        } catch (Exception e) {
            throw new RuntimeException("Registration failed", e);
        } finally {
            CryptoUtils.zeroize(privateKeyBytes);
        }
    }

    public Map<String, Object> login(LoginRequest request) {
        User user = userRepository.findByUsername(request.getUsername())
                .orElseThrow(() -> new IllegalArgumentException("Invalid credentials"));

        if (!passwordEncoder.matches(request.getPassword(), user.getPasswordHash())) {
            throw new IllegalArgumentException("Invalid credentials");
        }
        if (user.isLocked()) {
            throw new IllegalStateException("Tài khoản đã bị khóa. Liên hệ quản trị viên.");
        }

        Role role = user.getRole() != null ? user.getRole() : Role.USER;
        String token = jwtService.generateToken(user.getId(), user.getUsername(), role.name());
        Map<String, Object> response = new HashMap<>();
        response.put("token", token);
        response.put("userId", user.getId());
        response.put("username", user.getUsername());
        response.put("role", role.name());
        return response;
    }
}
