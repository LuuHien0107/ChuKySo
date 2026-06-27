package com.dss.core.util;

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
 * Tiện ích mật mã học phía Core Service.
 * Chứa các thuật toán sinh salt, dẫn xuất khóa AES qua PBKDF2, mã hóa/giải mã đối xứng AES-GCM-256
 * và cơ chế làm sạch bộ nhớ RAM (Zeroization).
 */
public final class CryptoUtils {

    // Số vòng lặp băm của thuật toán PBKDF2 (100.000 vòng để bảo mật tối đa)
    private static final int PBKDF2_ITERATIONS = 100_000;
    private static final int AES_KEY_SIZE = 256;
    private static final int GCM_IV_LENGTH = 12; // IV 12 byte an toàn cho AES-GCM
    private static final int GCM_TAG_LENGTH = 128; // Authentication Tag 128 bit
    private static final String PBKDF2_ALGORITHM = "PBKDF2WithHmacSHA256";
    private static final String AES_ALGORITHM = "AES/GCM/NoPadding";

    private CryptoUtils() {
    }

    /**
     * Dẫn xuất khóa AES-256 từ PIN người dùng kết hợp salt ngẫu nhiên.
     */
    public static byte[] deriveAesKey(String pin, byte[] salt) throws Exception {
        KeySpec spec = new PBEKeySpec(pin.toCharArray(), salt, PBKDF2_ITERATIONS, AES_KEY_SIZE);
        SecretKeyFactory factory = SecretKeyFactory.getInstance(PBKDF2_ALGORITHM);
        return factory.generateSecret(spec).getEncoded();
    }

    /**
     * Sinh salt ngẫu nhiên 16 byte sử dụng SecureRandom.
     */
    public static byte[] generateSalt() {
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        return salt;
    }

    /**
     * Mã hóa Private Key thô bằng AES-256-GCM.
     */
    public static String encryptPrivateKey(byte[] privateKeyBytes, String pin, byte[] salt) throws Exception {
        byte[] aesKeyBytes = deriveAesKey(pin, salt);
        SecretKey aesKey = new SecretKeySpec(aesKeyBytes, "AES");
        Arrays.fill(aesKeyBytes, (byte) 0);

        byte[] iv = new byte[GCM_IV_LENGTH];
        new SecureRandom().nextBytes(iv);

        Cipher cipher = Cipher.getInstance(AES_ALGORITHM);
        cipher.init(Cipher.ENCRYPT_MODE, aesKey, new GCMParameterSpec(GCM_TAG_LENGTH, iv));
        byte[] encrypted = cipher.doFinal(privateKeyBytes);

        byte[] combined = new byte[iv.length + encrypted.length];
        System.arraycopy(iv, 0, combined, 0, iv.length);
        System.arraycopy(encrypted, 0, combined, iv.length, encrypted.length);
        return Base64.getEncoder().encodeToString(combined);
    }

    /**
     * Giải mã Private Key thô bằng AES-256-GCM từ chuỗi Base64 và mã PIN của người dùng.
     *
     * @param encryptedBase64 dữ liệu IV + Ciphertext ở dạng Base64
     * @param pin mã PIN thô người dùng gửi
     * @param salt salt ngẫu nhiên đã lưu cùng Certificate
     * @return mảng byte chứa khóa bí mật Private Key thô (đã giải mã)
     */
    public static byte[] decryptPrivateKey(String encryptedBase64, String pin, byte[] salt) throws Exception {
        // 1. Decode dữ liệu Base64 thành mảng byte gộp
        byte[] combined = Base64.getDecoder().decode(encryptedBase64);
        
        // 2. Bóc tách 12 byte đầu làm Vector khởi tạo (IV)
        byte[] iv = Arrays.copyOfRange(combined, 0, GCM_IV_LENGTH);
        
        // 3. Phần còn lại của mảng là Ciphertext cần giải mã
        byte[] ciphertext = Arrays.copyOfRange(combined, GCM_IV_LENGTH, combined.length);

        // 4. Tạo lại khóa giải mã AES-256 từ PIN người dùng nhập và salt
        byte[] aesKeyBytes = deriveAesKey(pin, salt);
        SecretKey aesKey = new SecretKeySpec(aesKeyBytes, "AES");
        
        // 5. Zeroization: Xóa mảng byte aesKeyBytes trong bộ nhớ ngay sau khi dựng xong SecretKey Spec
        Arrays.fill(aesKeyBytes, (byte) 0);

        // 6. Cấu hình Cipher chế độ giải mã AES-GCM
        Cipher cipher = Cipher.getInstance(AES_ALGORITHM);
        cipher.init(Cipher.DECRYPT_MODE, aesKey, new GCMParameterSpec(GCM_TAG_LENGTH, iv));
        
        // 7. Giải mã thu lại Private Key thô (Nếu PIN sai sẽ ném ra BadPaddingException tại đây)
        return cipher.doFinal(ciphertext);
    }

    /**
     * Phương thức giải phóng bộ nhớ (Zeroization):
     * Ghi đè toàn bộ các phần tử trong mảng bằng giá trị 0 nhằm xóa sạch dữ liệu nhạy cảm khỏi RAM cục bộ.
     */
    public static void zeroize(byte[] data) {
        if (data != null) {
            Arrays.fill(data, (byte) 0);
        }
    }
}
