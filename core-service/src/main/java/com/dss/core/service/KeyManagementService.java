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

@Service
@RequiredArgsConstructor
public class KeyManagementService {

    private final CertificateRepository certificateRepository;

    public PrivateKey recoverPrivateKey(String userId, String pin) throws Exception {
        byte[] privateKeyBytes = recoverPrivateKeyBytes(userId, pin);
        try {
            KeyFactory keyFactory = KeyFactory.getInstance("RSA");
            return keyFactory.generatePrivate(new PKCS8EncodedKeySpec(privateKeyBytes));
        } finally {
            CryptoUtils.zeroize(privateKeyBytes);
        }
    }

    public byte[] recoverPrivateKeyBytes(String userId, String pin) throws Exception {
        Certificate cert = certificateRepository.findByUserIdAndStatus(userId, "ACTIVE")
                .orElseThrow(() -> new IllegalStateException("Certificate not found for user: " + userId));

        byte[] salt = Base64.getDecoder().decode(cert.getSalt());
        try {
            return CryptoUtils.decryptPrivateKey(cert.getEncryptedPrivateKey(), pin, salt);
        } catch (BadPaddingException e) {
            throw new IllegalArgumentException("Invalid PIN", e);
        }
    }

    public String getPublicKeyBase64(String userId) {
        return certificateRepository.findByUserIdAndStatus(userId, "ACTIVE")
                .map(Certificate::getPublicKey)
                .orElseThrow(() -> new IllegalStateException("Certificate not found for user: " + userId));
    }
}
