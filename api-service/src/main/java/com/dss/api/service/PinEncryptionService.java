package com.dss.api.service;

import org.springframework.stereotype.Service;

import javax.crypto.Cipher;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

@Service
public class PinEncryptionService {

    private final CacheService cacheService;

    public PinEncryptionService(CacheService cacheService) {
        this.cacheService = cacheService;
    }

    public String encryptPin(String pin) throws Exception {
        String publicKeyBase64 = cacheService.getCorePublicKey();
        if (publicKeyBase64 == null) {
            throw new IllegalStateException("Core service public key not available. Ensure core-service is running.");
        }

        byte[] keyBytes = Base64.getDecoder().decode(publicKeyBase64);
        KeyFactory keyFactory = KeyFactory.getInstance("RSA");
        PublicKey publicKey = keyFactory.generatePublic(new X509EncodedKeySpec(keyBytes));

        Cipher cipher = Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding");
        cipher.init(Cipher.ENCRYPT_MODE, publicKey);
        byte[] encrypted = cipher.doFinal(pin.getBytes());
        return Base64.getEncoder().encodeToString(encrypted);
    }
}
