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

/**
 * Thành phần lắng nghe hàng đợi RabbitMQ để tiêu thụ (consume) và xử lý yêu cầu ký số PDF.
 * Triển khai luồng nghiệp vụ ký số bất đồng bộ chính của hệ thống.
 */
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

    /**
     * Phương thức lắng nghe tin nhắn từ RabbitMQ. Khi có yêu cầu ký mới, phương thức này tự động chạy.
     */
    @RabbitListener(queues = "${rabbitmq.queue.signing-requests}")
    public void consumeSigningRequest(SigningMessage message) {
        long startTime = System.currentTimeMillis();
        String traceId = message.getTraceId();
        String userId = message.getUserId();

        StructuredLogger.log(log, "INFO", traceId, userId, "CONSUME_MESSAGE",
                "Consumed signing request from RabbitMQ", null);

        // 1. Tìm thông tin Job ký số trong MongoDB qua traceId
        SigningJob job = signingJobRepository.findByTraceId(traceId)
                .orElseThrow(() -> new IllegalStateException("Signing job not found: " + traceId));

        // Cập nhật trạng thái Job sang PROCESSING (đang xử lý)
        job.setStatus("PROCESSING");
        signingJobRepository.save(job);

        byte[] privateKeyBytes = null;
        PrivateKey privateKey = null;
        String pin = null;

        try {
            // 2. Dùng khóa bí mật của Core Service giải mã mã PIN RSA-OAEP người dùng đã gửi
            pin = pinEncryptionService.decryptPin(message.getEncryptedPin());
            StructuredLogger.log(log, "INFO", traceId, userId, "PIN_DECRYPTED",
                    "PIN decrypted successfully", System.currentTimeMillis() - startTime);

            // 3. Khôi phục mảng byte Private Key thô của người dùng (giải mã AES bằng mã PIN và salt)
            privateKeyBytes = keyManagementService.recoverPrivateKeyBytes(userId, pin);
            
            // Dựng thực thể PrivateKey RSA từ mảng byte thông qua KeyFactory
            KeyFactory keyFactory = KeyFactory.getInstance("RSA");
            privateKey = keyFactory.generatePrivate(new PKCS8EncodedKeySpec(privateKeyBytes));

            StructuredLogger.log(log, "INFO", traceId, userId, "KEY_RECOVERED",
                    "Private key recovered successfully", System.currentTimeMillis() - startTime);

            // Lấy khóa công khai của người dùng trong DB MongoDB để ký PDF
            String publicKeyBase64 = keyManagementService.getPublicKeyBase64(userId);
            List<String> signedPaths = new ArrayList<>();

            // 4. Vòng lặp duyệt qua danh sách tài liệu cần ký số
            for (String documentId : message.getDocumentIds()) {
                DocumentEntity doc = documentRepository.findById(documentId)
                        .orElseThrow(() -> new IllegalStateException("Document not found: " + documentId));

                // Đổi trạng thái tài liệu sang SIGNING (đang ký)
                doc.setStatus("SIGNING");
                documentRepository.save(doc);

                // Tải tài liệu PDF gốc từ MinIO
                byte[] originalPdf = minIOStorageService.downloadFile(ORIGINAL_BUCKET, doc.getMinioPath());
                
                // Thực thi ký số chuẩn PAdES/PKCS#7 sử dụng thư viện iText 7
                byte[] signedPdf = pdfSigningService.signPdfWithKeyPair(originalPdf, privateKey, publicKeyBase64);

                // Upload tệp PDF đã ký lên bucket 'signed-documents' trên MinIO
                String objectName = userId + "/" + UUID.randomUUID() + "_signed.pdf";
                minIOStorageService.uploadSignedPdf(objectName, signedPdf);
                String signedPath = "signed-documents/" + objectName;

                // Lưu thông tin tệp đã ký vào MongoDB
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

            // 5. Cập nhật Job sang trạng thái hoàn thành COMPLETED
            job.setStatus("COMPLETED");
            job.setSignedFilePaths(signedPaths);
            job.setCompletedAt(Instant.now());
            signingJobRepository.save(job);

            // Đồng bộ trạng thái COMPLETED lên Redis Cache hỗ trợ Polling API
            cacheJobStatus(traceId, "COMPLETED", signedPaths);

            StructuredLogger.log(log, "INFO", traceId, userId, "JOB_STATUS_UPDATED",
                    "Signing job completed", System.currentTimeMillis() - startTime);

        } catch (IllegalArgumentException e) {
            // Sai mã PIN hoặc lỗi giải mã thông thường
            handleFailure(job, traceId, userId, "Invalid PIN or decryption failed", e);
        } catch (Exception e) {
            // Các lỗi hệ thống khác
            handleFailure(job, traceId, userId, e.getMessage(), e);
        } finally {
            // 6. Cơ chế bảo mật Zeroization:
            // Khối finally luôn thực thi nhằm đảm bảo xóa sạch dấu vết Private Key trong RAM
            if (privateKeyBytes != null) {
                CryptoUtils.zeroize(privateKeyBytes);
            }
            pin = null; // Hủy biến lưu mã PIN thô
            StructuredLogger.log(log, "INFO", traceId, userId, "ZEROIZATION_DONE",
                    "Private key zeroized from memory", System.currentTimeMillis() - startTime);
        }
    }

    /**
     * Phương thức xử lý khi Job ký số thất bại (Sai PIN hoặc Lỗi hệ thống)
     */
    private void handleFailure(SigningJob job, String traceId, String userId, String error, Exception e) {
        job.setStatus("FAILED");
        job.setErrorMessage(error);
        job.setCompletedAt(Instant.now());
        signingJobRepository.save(job);
        
        // Lưu cache lỗi lên Redis
        cacheJobStatus(traceId, "FAILED", null, error);
        
        StructuredLogger.log(log, "ERROR", traceId, userId, "JOB_FAILED", error, null);
        log.error("Signing failed for traceId={}", traceId, e);
    }

    private void cacheJobStatus(String traceId, String status, List<String> signedPaths) {
        cacheJobStatus(traceId, status, signedPaths, null);
    }

    /**
     * Ghi trạng thái Job ký lên Redis Cache với TTL 5 phút
     */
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
