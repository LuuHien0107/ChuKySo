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

@Service
public class PdfSigningService {

    static {
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(new BouncyCastleProvider());
        }
    }

    public byte[] signPdfWithKeyPair(byte[] pdfBytes, PrivateKey privateKey, String certificateBase64) throws Exception {
        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();

        PdfReader reader = new PdfReader(new ByteArrayInputStream(pdfBytes));
        PdfSigner signer = new PdfSigner(reader, outputStream, new StampingProperties());

        signer.setFieldName("Signature1");
        signer.getSignatureAppearance()
                .setReason("Digital Signature System")
                .setLocation("Vietnam");
        signer.setSignDate(Calendar.getInstance());

        IExternalDigest digest = new BouncyCastleDigest();
        IExternalSignature signature = new PrivateKeySignature(privateKey, DigestAlgorithms.SHA256, "BC");

        Certificate[] chain = buildCertificateChain(certificateBase64);
        signer.signDetached(digest, signature, chain, null, null, null, 0, PdfSigner.CryptoStandard.CADES);

        return outputStream.toByteArray();
    }

    private Certificate[] buildCertificateChain(String certificateBase64) throws Exception {
        byte[] certBytes = java.util.Base64.getDecoder().decode(certificateBase64);
        CertificateFactory factory = CertificateFactory.getInstance("X.509");
        java.security.cert.Certificate cert = factory.generateCertificate(new ByteArrayInputStream(certBytes));
        return new Certificate[]{cert};
    }
}
