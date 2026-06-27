package com.dss.core.service;

import com.dss.core.model.Certificate;
import com.dss.core.repository.CertificateRepository;
import com.dss.core.util.CryptoUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import javax.crypto.BadPaddingException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Base64;

/**
 * Dịch vụ quản lý khóa và chứng thư số phía Core Service.
 * Chịu trách nhiệm truy xuất chứng thư của người dùng từ MongoDB và phục hồi khóa Private Key thô bằng mã PIN.
 */
@Service
@RequiredArgsConstructor
public class KeyManagementService {

    private final CertificateRepository certificateRepository;

    /**
     * Khôi phục thực thể PrivateKey (dạng đối tượng dùng để ký) từ userId và mã PIN của người dùng.
     */
    public PrivateKey recoverPrivateKey(String userId, String pin) throws Exception {
        // 1. Giải mã lấy mảng byte khóa Private Key thô
        byte[] privateKeyBytes = recoverPrivateKeyBytes(userId, pin);
        try {
            // 2. Dựng đối tượng PrivateKey từ mảng byte sử dụng PKCS8EncodedKeySpec
            KeyFactory keyFactory = KeyFactory.getInstance("RSA");
            return keyFactory.generatePrivate(new PKCS8EncodedKeySpec(privateKeyBytes));
        } finally {
            // Zeroization: Xóa sạch mảng byte thô trong bộ nhớ ngay lập tức
            CryptoUtils.zeroize(privateKeyBytes);
        }
    }

    /**
     * Giải mã và khôi phục mảng byte của Private Key thô.
     * Sử dụng PIN và salt để tạo lại khóa AES giải mã thực thể lưu trong DB MongoDB.
     */
    public byte[] recoverPrivateKeyBytes(String userId, String pin) throws Exception {
        // 1. Truy vấn chứng chỉ ACTIVE của người dùng từ Database MongoDB
        Certificate cert = certificateRepository.findByUserIdAndStatus(userId, "ACTIVE")
                .orElseThrow(() -> new IllegalStateException("Certificate not found for user: " + userId));

        // 2. Decode chuỗi Base64 salt thành mảng byte
        byte[] salt = Base64.getDecoder().decode(cert.getSalt());
        try {
            // 3. Giải mã Private Key bằng mã PIN người dùng cung cấp
            return CryptoUtils.decryptPrivateKey(cert.getEncryptedPrivateKey(), pin, salt);
        } catch (BadPaddingException e) {
            // Trường hợp sai mã PIN dẫn đến việc giải mã AES lỗi (sai Auth Tag)
            throw new IllegalArgumentException("Invalid PIN", e);
        }
    }

    /**
     * Lấy chuỗi Base64 Khóa công khai (Public Key) của người dùng từ DB MongoDB.
     */
    public String getPublicKeyBase64(String userId) {
        return certificateRepository.findByUserIdAndStatus(userId, "ACTIVE")
                .map(Certificate::getPublicKey)
                .orElseThrow(() -> new IllegalStateException("Certificate not found for user: " + userId));
    }
}
