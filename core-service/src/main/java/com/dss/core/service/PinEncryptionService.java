package com.dss.core.service;

import jakarta.annotation.PostConstruct;
import lombok.Getter;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import javax.crypto.Cipher;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.time.Duration;
import java.util.Base64;

/**
 * Dịch vụ giải mã mã PIN phía Core Service.
 * Quản lý cặp khóa RSA tạm thời của riêng Core Service, lưu Public Key lên Redis lúc khởi động
 * và dùng Private Key trong RAM để giải mã RSA-OAEP mã PIN người dùng gửi qua RabbitMQ.
 */
@Service
public class PinEncryptionService {

    private static final String REDIS_CORE_PUBLIC_KEY = "core:publicKey";

    private final StringRedisTemplate redisTemplate;
    
    // Khóa riêng tư RSA của Core, chỉ lưu trong RAM để bảo mật
    private PrivateKey corePrivateKey;

    @Getter
    private PublicKey corePublicKey;

    public PinEncryptionService(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    /**
     * Phương thức khởi tạo tự động chạy ngay sau khi Spring Service Bean được khởi dựng.
     * Sinh cặp khóa RSA động độ dài 2048-bit và ghi Public Key lên Redis Cache.
     */
    @PostConstruct
    public void init() throws Exception {
        // 1. Sinh cặp khóa RSA 2048-bit
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair keyPair = generator.generateKeyPair();
        
        // 2. Lưu trữ nội bộ Private & Public key của Core
        this.corePrivateKey = keyPair.getPrivate();
        this.corePublicKey = keyPair.getPublic();

        // 3. Đưa Public Key lên Redis để API Service lấy dùng mã hóa PIN
        String publicKeyBase64 = Base64.getEncoder().encodeToString(corePublicKey.getEncoded());
        redisTemplate.opsForValue().set(REDIS_CORE_PUBLIC_KEY, publicKeyBase64, Duration.ofHours(24));
    }

    /**
     * Giải mã mã PIN (Base64) bằng cách dùng corePrivateKey của Core Service.
     * Sử dụng thuật toán RSA kết hợp padding OAEP độ an toàn cao.
     */
    public String decryptPin(String encryptedPinBase64) throws Exception {
        // 1. Giải mã chuỗi Base64
        byte[] encryptedBytes = Base64.getDecoder().decode(encryptedPinBase64);
        
        // 2. Khởi tạo đối tượng Cipher để thực thi giải mã RSA-OAEP
        Cipher cipher = Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding");
        cipher.init(Cipher.DECRYPT_MODE, corePrivateKey);
        
        // 3. Thực thi giải mã và chuyển đổi kết quả về chuỗi String PIN thô
        byte[] decrypted = cipher.doFinal(encryptedBytes);
        return new String(decrypted);
    }

    /**
     * Tiện ích dựng lại đối tượng PublicKey từ chuỗi Base64.
     */
    public static PublicKey decodePublicKey(String base64) throws Exception {
        byte[] keyBytes = Base64.getDecoder().decode(base64);
        KeyFactory keyFactory = KeyFactory.getInstance("RSA");
        return keyFactory.generatePublic(new X509EncodedKeySpec(keyBytes));
    }
}
