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

@Service
public class PinEncryptionService {

    private static final String REDIS_CORE_PUBLIC_KEY = "core:publicKey";

    private final StringRedisTemplate redisTemplate;
    private PrivateKey corePrivateKey;

    @Getter
    private PublicKey corePublicKey;

    public PinEncryptionService(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    @PostConstruct
    public void init() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair keyPair = generator.generateKeyPair();
        this.corePrivateKey = keyPair.getPrivate();
        this.corePublicKey = keyPair.getPublic();

        String publicKeyBase64 = Base64.getEncoder().encodeToString(corePublicKey.getEncoded());
        redisTemplate.opsForValue().set(REDIS_CORE_PUBLIC_KEY, publicKeyBase64, Duration.ofHours(24));
    }

    public String decryptPin(String encryptedPinBase64) throws Exception {
        byte[] encryptedBytes = Base64.getDecoder().decode(encryptedPinBase64);
        Cipher cipher = Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding");
        cipher.init(Cipher.DECRYPT_MODE, corePrivateKey);
        byte[] decrypted = cipher.doFinal(encryptedBytes);
        return new String(decrypted);
    }

    public static PublicKey decodePublicKey(String base64) throws Exception {
        byte[] keyBytes = Base64.getDecoder().decode(base64);
        KeyFactory keyFactory = KeyFactory.getInstance("RSA");
        return keyFactory.generatePublic(new X509EncodedKeySpec(keyBytes));
    }
}
