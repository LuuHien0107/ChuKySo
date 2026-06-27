package com.dss.core.service;

import com.itextpdf.kernel.pdf.PdfReader;
import com.itextpdf.kernel.pdf.StampingProperties;
import com.itextpdf.signatures.BouncyCastleDigest;
import com.itextpdf.signatures.DigestAlgorithms;
import com.itextpdf.signatures.IExternalDigest;
import com.itextpdf.signatures.IExternalSignature;
import com.itextpdf.signatures.PdfSigner;
import com.itextpdf.signatures.PrivateKeySignature;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.springframework.stereotype.Service;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.security.PrivateKey;
import java.security.Security;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.util.Calendar;

/**
 * Dịch vụ ký số tệp tin PDF sử dụng thư viện iText 7.
 * Đóng gói chữ ký số và chứng thư số của người dùng nhúng trực tiếp vào file PDF theo chuẩn PAdES / PKCS#7.
 */
@Service
public class PdfSigningService {

    // Khởi tạo và đăng ký nhà cung cấp bảo mật BouncyCastle để hỗ trợ các thuật toán ký số nâng cao
    static {
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(new BouncyCastleProvider());
        }
    }

    /**
     * Ký số tệp PDF đầu vào bằng khóa bí mật (PrivateKey) và chứng chỉ công khai (Certificate).
     *
     * @param pdfBytes mảng byte của file PDF gốc
     * @param privateKey khóa bí mật PrivateKey dùng để ký
     * @param certificateBase64 chứng chỉ công khai X.509 Base64
     * @return mảng byte của file PDF sau khi đã được ký số
     */
    public byte[] signPdfWithKeyPair(byte[] pdfBytes, PrivateKey privateKey, String certificateBase64) throws Exception {
        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();

        // 1. Tạo đối tượng PdfReader từ luồng byte PDF gốc
        PdfReader reader = new PdfReader(new ByteArrayInputStream(pdfBytes));
        
        // 2. Khởi tạo đối tượng PdfSigner của iText để quản lý quá trình đóng chữ ký số
        PdfSigner signer = new PdfSigner(reader, outputStream, new StampingProperties());

        // 3. Cấu hình giao diện và thông tin hiển thị của chữ ký số
        signer.setFieldName("Signature1");
        signer.getSignatureAppearance()
                .setReason("Digital Signature System") // Lý do ký
                .setLocation("Vietnam");              // Địa điểm ký
        signer.setSignDate(Calendar.getInstance());  // Thời gian ký (lấy giờ hiện tại hệ thống)

        // 4. Khai báo các đối tượng mã băm (Digest) và chữ ký (Signature) ngoại vi
        IExternalDigest digest = new BouncyCastleDigest();
        IExternalSignature signature = new PrivateKeySignature(privateKey, DigestAlgorithms.SHA256, "BC");

        // 5. Dựng lại chuỗi chứng chỉ (Certificate Chain) từ chuỗi Base64
        Certificate[] chain = buildCertificateChain(certificateBase64);
        
        // 6. Thực thi ký tách rời (detached signing) theo chuẩn CAdES / PAdES kết hợp mã băm SHA-256
        signer.signDetached(digest, signature, chain, null, null, null, 0, PdfSigner.CryptoStandard.CADES);

        return outputStream.toByteArray();
    }

    /**
     * Hàm phụ trợ dựng lại mảng đối tượng Certificate từ chuỗi Base64.
     */
    private Certificate[] buildCertificateChain(String certificateBase64) throws Exception {
        byte[] certBytes = java.util.Base64.getDecoder().decode(certificateBase64);
        CertificateFactory factory = CertificateFactory.getInstance("X.509");
        java.security.cert.Certificate cert = factory.generateCertificate(new ByteArrayInputStream(certBytes));
        return new Certificate[]{cert};
    }
}
