package com.dss.core.consumer;

import com.dss.core.dto.SigningMessage;
import com.dss.core.model.DocumentEntity;
import com.dss.core.model.SigningJob;
import com.dss.core.repository.DocumentRepository;
import com.dss.core.repository.SigningJobRepository;
import com.dss.core.service.KeyManagementService;
import com.dss.core.service.MinIOStorageService;
import com.dss.core.service.PdfSigningService;
import com.dss.core.service.PinEncryptionService;
import com.dss.core.util.CryptoUtils;
import com.dss.core.util.StructuredLogger;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class SigningConsumer {

    private static final Logger log = LoggerFactory.getLogger(SigningConsumer.class);
    private static final String ORIGINAL_BUCKET = "original-documents";

    private final PinEncryptionService pinEncryptionService;
    private final KeyManagementService keyManagementService;
    private final PdfSigningService pdfSigningService;
    private final MinIOStorageService minIOStorageService;
    private final SigningJobRepository signingJobRepository;
    private final DocumentRepository documentRepository;
    private final StringRedisTemplate redisTemplate;

    @RabbitListener(queues = "${rabbitmq.queue.signing-requests}")
    public void consumeSigningRequest(SigningMessage message) {
        long startTime = System.currentTimeMillis();
        String traceId = message.getTraceId();
        String userId = message.getUserId();

        StructuredLogger.log(log, "INFO", traceId, userId, "CONSUME_MESSAGE",
                "Consumed signing request from RabbitMQ", null);

        SigningJob job = signingJobRepository.findByTraceId(traceId)
                .orElseThrow(() -> new IllegalStateException("Signing job not found: " + traceId));

        job.setStatus("PROCESSING");
        signingJobRepository.save(job);

        byte[] privateKeyBytes = null;
        PrivateKey privateKey = null;
        String pin = null;

        try {
            pin = pinEncryptionService.decryptPin(message.getEncryptedPin());
            StructuredLogger.log(log, "INFO", traceId, userId, "PIN_DECRYPTED",
                    "PIN decrypted successfully", System.currentTimeMillis() - startTime);

            privateKeyBytes = keyManagementService.recoverPrivateKeyBytes(userId, pin);
            KeyFactory keyFactory = KeyFactory.getInstance("RSA");
            privateKey = keyFactory.generatePrivate(new PKCS8EncodedKeySpec(privateKeyBytes));

            StructuredLogger.log(log, "INFO", traceId, userId, "KEY_RECOVERED",
                    "Private key recovered successfully", System.currentTimeMillis() - startTime);

            String publicKeyBase64 = keyManagementService.getPublicKeyBase64(userId);
            List<String> signedPaths = new ArrayList<>();

            for (String documentId : message.getDocumentIds()) {
                DocumentEntity doc = documentRepository.findById(documentId)
                        .orElseThrow(() -> new IllegalStateException("Document not found: " + documentId));

                doc.setStatus("SIGNING");
                documentRepository.save(doc);

                byte[] originalPdf = minIOStorageService.downloadFile(ORIGINAL_BUCKET, doc.getMinioPath());
                byte[] signedPdf = pdfSigningService.signPdfWithKeyPair(originalPdf, privateKey, publicKeyBase64);

                String objectName = userId + "/" + UUID.randomUUID() + "_signed.pdf";
                minIOStorageService.uploadSignedPdf(objectName, signedPdf);
                String signedPath = "signed-documents/" + objectName;

                doc.setSignedMinioPath(signedPath);
                doc.setSignedAt(Instant.now());
                doc.setStatus("SIGNED");
                documentRepository.save(doc);

                signedPaths.add(signedPath);

                StructuredLogger.log(log, "INFO", traceId, userId, "PDF_SIGNED",
                        "PDF signed: " + doc.getOriginalFileName(), null);
                StructuredLogger.log(log, "INFO", traceId, userId, "UPLOAD_COMPLETED",
                        "Signed PDF uploaded to MinIO: " + signedPath, null);
            }

            job.setStatus("COMPLETED");
            job.setSignedFilePaths(signedPaths);
            job.setCompletedAt(Instant.now());
            signingJobRepository.save(job);

            cacheJobStatus(traceId, "COMPLETED", signedPaths);

            StructuredLogger.log(log, "INFO", traceId, userId, "JOB_STATUS_UPDATED",
                    "Signing job completed", System.currentTimeMillis() - startTime);

        } catch (IllegalArgumentException e) {
            handleFailure(job, traceId, userId, "Invalid PIN or decryption failed", e);
        } catch (Exception e) {
            handleFailure(job, traceId, userId, e.getMessage(), e);
        } finally {
            if (privateKeyBytes != null) {
                CryptoUtils.zeroize(privateKeyBytes);
            }
            pin = null;
            StructuredLogger.log(log, "INFO", traceId, userId, "ZEROIZATION_DONE",
                    "Private key zeroized from memory", System.currentTimeMillis() - startTime);
        }
    }

    private void handleFailure(SigningJob job, String traceId, String userId, String error, Exception e) {
        job.setStatus("FAILED");
        job.setErrorMessage(error);
        job.setCompletedAt(Instant.now());
        signingJobRepository.save(job);
        cacheJobStatus(traceId, "FAILED", null, error);
        StructuredLogger.log(log, "ERROR", traceId, userId, "JOB_FAILED", error, null);
        log.error("Signing failed for traceId={}", traceId, e);
    }

    private void cacheJobStatus(String traceId, String status, List<String> signedPaths) {
        cacheJobStatus(traceId, status, signedPaths, null);
    }

    private void cacheJobStatus(String traceId, String status, List<String> signedPaths, String errorMessage) {
        String value = status;
        if ("COMPLETED".equals(status) && signedPaths != null && !signedPaths.isEmpty()) {
            value = status + "|" + String.join(",", signedPaths);
        } else if ("FAILED".equals(status) && errorMessage != null && !errorMessage.isBlank()) {
            value = status + "|" + errorMessage;
        }
        redisTemplate.opsForValue().set("job:" + traceId, value, Duration.ofMinutes(5));
    }
}
