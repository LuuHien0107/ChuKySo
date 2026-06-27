package com.dss.api.util;

import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.cert.X509CertificateHolder;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.operator.ContentSigner;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;

import java.math.BigInteger;
import java.security.KeyPair;
import java.security.cert.X509Certificate;
import java.util.Base64;
import java.util.Date;

/**
 * Tiện ích hỗ trợ tạo chứng thư số (Digital Certificate) X.509 tự ký.
 * Sử dụng thư viện BouncyCastle để tạo chứng thư dạng X.509 chứa Public Key của người dùng.
 */
public final class CertificateHelper {

    private CertificateHelper() {
    }

    /**
     * Tạo chứng thư số X.509 tự ký từ cặp khóa RSA của người dùng và chuyển đổi thành dạng chuỗi Base64.
     *
     * @param keyPair cặp khóa RSA gồm Public & Private key
     * @param username tên người dùng làm tên chủ thể (Subject DN)
     * @return chuỗi Base64 của chứng chỉ được mã hóa DER
     */
    public static String createSelfSignedCertificateBase64(KeyPair keyPair, String username) throws Exception {
        // 1. Xác định tên chủ thể phát hành và sở hữu (ở đây tự ký nên Issuer = Subject)
        X500Name issuer = new X500Name("CN=" + username + ", O=Digital Signature System, C=VN");
        
        // 2. Sinh số Serial Number duy nhất cho chứng chỉ dựa trên thời gian hệ thống
        BigInteger serial = BigInteger.valueOf(System.currentTimeMillis());
        
        // 3. Thiết lập thời hạn hiệu lực của chứng chỉ: từ lúc tạo và kéo dài trong 365 ngày (1 năm)
        Date notBefore = new Date();
        Date notAfter = new Date(notBefore.getTime() + 365L * 24 * 60 * 60 * 1000);

        // 4. Khởi tạo đối tượng Builder để xây dựng chứng chỉ X.509 version 3
        JcaX509v3CertificateBuilder certBuilder = new JcaX509v3CertificateBuilder(
                issuer, serial, notBefore, notAfter, issuer, keyPair.getPublic());

        // 5. Khởi tạo bộ ký nội dung (ContentSigner) sử dụng giải thuật ký SHA256withRSA bằng Private Key của User
        ContentSigner signer = new JcaContentSignerBuilder("SHA256withRSA")
                .build(keyPair.getPrivate());

        // 6. Xây dựng chứng thư và chuyển đổi về lớp chuẩn Java X509Certificate
        X509CertificateHolder certHolder = certBuilder.build(signer);
        X509Certificate certificate = new JcaX509CertificateConverter().getCertificate(certHolder);
        
        // Trả về chuỗi Base64 encoded của chứng chỉ
        return Base64.getEncoder().encodeToString(certificate.getEncoded());
    }
}
