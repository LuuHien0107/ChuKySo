package com.dss.api.service;

import org.springframework.stereotype.Service;

import javax.crypto.Cipher;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

/**
 * Dịch vụ mã hóa mã PIN của người dùng trước khi gửi vào hàng đợi thông điệp RabbitMQ.
 * Đảm bảo mã PIN thô không bao giờ truyền đi dưới dạng văn bản rõ (plaintext).
 */
@Service
public class PinEncryptionService {

    private final CacheService cacheService;

    public PinEncryptionService(CacheService cacheService) {
        this.cacheService = cacheService;
    }

    /**
     * Thực hiện mã hóa mã PIN bằng thuật toán mã hóa bất đối xứng RSA-OAEP.
     * Sử dụng Public Key tạm thời của Core Service được cache ở Redis.
     *
     * @param pin mã PIN 6 số dạng thô
     * @return chuỗi mã hóa dạng Base64
     */
    public String encryptPin(String pin) throws Exception {
        // 1. Truy cập Redis lấy khóa công khai Base64 của Core Service
        String publicKeyBase64 = cacheService.getCorePublicKey();
        if (publicKeyBase64 == null) {
            throw new IllegalStateException("Core service public key not available. Ensure core-service is running.");
        }

        // 2. Decode chuỗi Base64 thành mảng byte để dựng lại thực thể PublicKey RSA
        byte[] keyBytes = Base64.getDecoder().decode(publicKeyBase64);
        KeyFactory keyFactory = KeyFactory.getInstance("RSA");
        PublicKey publicKey = keyFactory.generatePublic(new X509EncodedKeySpec(keyBytes));

        // 3. Khởi tạo đối tượng Cipher sử dụng thuật toán RSA kết hợp padding OAEP (SHA-256)
        Cipher cipher = Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding");
        cipher.init(Cipher.ENCRYPT_MODE, publicKey);
        
        // 4. Thực thi mã hóa và chuyển đổi mảng byte mã hóa thành chuỗi Base64
        byte[] encrypted = cipher.doFinal(pin.getBytes());
        return Base64.getEncoder().encodeToString(encrypted);
    }
}
