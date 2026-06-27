package com.dss.api.util;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import java.security.SecureRandom;
import java.security.spec.KeySpec;
import java.util.Arrays;
import java.util.Base64;

/**
 * Tiện ích mã hóa bảo mật của API Service.
 * Chứa các thuật toán sinh PIN, sinh salt, dẫn xuất khóa AES bằng PBKDF2 và mã hóa Private Key bằng AES-GCM.
 */
public final class CryptoUtils {

    // Số vòng lặp cực lớn giúp PBKDF2 chống lại tấn công dò mã (brute-force)
    private static final int PBKDF2_ITERATIONS = 100_000;
    private static final int AES_KEY_SIZE = 256;
    private static final int GCM_IV_LENGTH = 12; // Độ dài Vector khởi tạo (IV) chuẩn AES-GCM
    private static final int GCM_TAG_LENGTH = 128; // Độ dài thẻ xác thực tính toàn vẹn (Auth Tag)

    private CryptoUtils() {
    }

    /**
     * Dẫn xuất khóa mã hóa AES từ mã PIN người dùng kết hợp với chuỗi salt.
     * Sử dụng giải thuật PBKDF2 kết hợp mã băm SHA-256 (PBKDF2WithHmacSHA256).
     */
    public static byte[] deriveAesKey(String pin, byte[] salt) throws Exception {
        KeySpec spec = new PBEKeySpec(pin.toCharArray(), salt, PBKDF2_ITERATIONS, AES_KEY_SIZE);
        SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
        return factory.generateSecret(spec).getEncoded();
    }

    /**
     * Sinh chuỗi Salt ngẫu nhiên 16 byte sử dụng bộ sinh số ngẫu nhiên an toàn SecureRandom.
     */
    public static byte[] generateSalt() {
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        return salt;
    }

    /**
     * Mã hóa Private Key thô của người dùng bằng giải thuật đối xứng siêu bảo mật AES-256-GCM.
     * Khóa mã hóa AES được dẫn xuất trực tiếp từ mã PIN của người dùng.
     */
    public static String encryptPrivateKey(byte[] privateKeyBytes, String pin, byte[] salt) throws Exception {
        // 1. Tạo khóa AES từ PIN và salt
        byte[] aesKeyBytes = deriveAesKey(pin, salt);
        SecretKey aesKey = new SecretKeySpec(aesKeyBytes, "AES");
        
        // 2. Làm sạch mảng byte aesKeyBytes trong RAM ngay sau khi khởi tạo SecretKeySpec
        Arrays.fill(aesKeyBytes, (byte) 0);

        // 3. Sinh vector khởi tạo (IV) ngẫu nhiên 12 byte cho chế độ GCM
        byte[] iv = new byte[GCM_IV_LENGTH];
        new SecureRandom().nextBytes(iv);

        // 4. Cấu hình thuật toán mã hóa AES/GCM/NoPadding
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, aesKey, new GCMParameterSpec(GCM_TAG_LENGTH, iv));
        
        // 5. Thực thi mã hóa Private Key dạng thô
        byte[] encrypted = cipher.doFinal(privateKeyBytes);

        // 6. Gộp IV và dữ liệu đã mã hóa (ciphertext) vào một mảng duy nhất để lưu trữ
        byte[] combined = new byte[iv.length + encrypted.length];
        System.arraycopy(iv, 0, combined, 0, iv.length);
        System.arraycopy(encrypted, 0, combined, iv.length, encrypted.length);
        
        // Trả về dạng Base64
        return Base64.getEncoder().encodeToString(combined);
    }

    /**
     * Phương thức giải phóng bộ nhớ (Zeroization):
     * Ghi đè toàn bộ các phần tử trong mảng bằng giá trị 0 nhằm xóa dấu vết khóa bí mật khỏi RAM.
     */
    public static void zeroize(byte[] data) {
        if (data != null) {
            Arrays.fill(data, (byte) 0);
        }
    }

    /**
     * Sinh mã PIN ngẫu nhiên gồm 6 chữ số phục vụ cho xác thực chữ ký.
     */
    public static String generatePin() {
        SecureRandom random = new SecureRandom();
        int pin = 100000 + random.nextInt(900000);
        return String.valueOf(pin);
    }
}
