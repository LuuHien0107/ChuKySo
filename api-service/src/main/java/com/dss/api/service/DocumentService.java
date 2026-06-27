package com.dss.api.service;

import com.dss.api.dto.SignRequest;
import com.dss.api.dto.SigningMessage;
import com.dss.api.model.DocumentEntity;
import com.dss.api.model.SigningJob;
import com.dss.api.repository.DocumentRepository;
import com.dss.api.repository.SigningJobRepository;
import com.dss.api.util.StructuredLogger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Dịch vụ xử lý tài liệu PDF: Quản lý đăng tải (Upload) tài liệu gốc,
 * thiết lập yêu cầu ký số bất đồng bộ qua hàng đợi, kiểm tra trạng thái tiến độ Job (Polling)
 * và trả về file PDF đã ký (Download).
 */
@Service
public class DocumentService {

    private static final Logger log = LoggerFactory.getLogger(DocumentService.class);

    private final DocumentRepository documentRepository;
    private final SigningJobRepository signingJobRepository;
    private final MinIOStorageService minIOStorageService;
    private final PinEncryptionService pinEncryptionService;
    private final CacheService cacheService;
    private final RabbitTemplate rabbitTemplate;
    private final String signingQueue;

    public DocumentService(DocumentRepository documentRepository,
                           SigningJobRepository signingJobRepository,
                           MinIOStorageService minIOStorageService,
                           PinEncryptionService pinEncryptionService,
                           CacheService cacheService,
                           RabbitTemplate rabbitTemplate,
                           @Value("${rabbitmq.queue.signing-requests}") String signingQueue) {
        this.documentRepository = documentRepository;
        this.signingJobRepository = signingJobRepository;
        this.minIOStorageService = minIOStorageService;
        this.pinEncryptionService = pinEncryptionService;
        this.cacheService = cacheService;
        this.rabbitTemplate = rabbitTemplate;
        this.signingQueue = signingQueue;
    }

    /**
     * Tải tài liệu PDF gốc lên hệ thống.
     * Lưu trữ vật lý file PDF trên MinIO bucket 'original-documents'
     * và ghi nhận siêu dữ liệu (metadata) vào MongoDB.
     */
    public Map<String, Object> uploadDocument(String userId, MultipartFile file) throws Exception {
        // Kiểm tra xem file có rỗng hoặc không phải file PDF không
        if (file.isEmpty() || !file.getOriginalFilename().toLowerCase().endsWith(".pdf")) {
            throw new IllegalArgumentException("Only PDF files are allowed");
        }

        // 1. Đẩy file PDF lên MinIO
        String minioPath = minIOStorageService.uploadOriginalPdf(userId, file);

        // 2. Tạo bản ghi tài liệu mới với status "UPLOADED" để lưu vào DB MongoDB
        DocumentEntity doc = new DocumentEntity();
        doc.setUserId(userId);
        doc.setOriginalFileName(file.getOriginalFilename());
        doc.setMinioPath(minioPath);
        doc.setUploadedAt(Instant.now());
        doc.setStatus("UPLOADED");
        doc = documentRepository.save(doc);

        Map<String, Object> response = new HashMap<>();
        response.put("id", doc.getId());
        response.put("originalFileName", doc.getOriginalFileName());
        response.put("status", doc.getStatus());
        response.put("uploadedAt", doc.getUploadedAt());
        return response;
    }

    /**
     * Lấy danh sách thông tin tài liệu PDF của một người dùng cụ thể.
     */
    public List<Map<String, Object>> listDocuments(String userId) {
        return documentRepository.findByUserIdOrderByUploadedAtDesc(userId).stream()
                .map(doc -> {
                    Map<String, Object> map = new HashMap<>();
                    map.put("id", doc.getId());
                    map.put("originalFileName", doc.getOriginalFileName());
                    map.put("status", doc.getStatus());
                    map.put("uploadedAt", doc.getUploadedAt());
                    map.put("signedAt", doc.getSignedAt());
                    return map;
                })
                .collect(Collectors.toList());
    }

    /**
     * Khởi tạo yêu cầu ký số bất đồng bộ.
     * Validate tệp tin sở hữu, mã hóa PIN của người dùng bằng khóa RSA của Core,
     * tạo bản ghi tiến độ Job ở MongoDB và publish tin nhắn vào hàng đợi RabbitMQ.
     */
    public Map<String, Object> requestSign(String userId, SignRequest request) throws Exception {
        String traceId = UUID.randomUUID().toString(); // Mã hóa vết (traceId) định danh duy nhất luồng nghiệp vụ này

        // 1. Xác thực quyền sở hữu: Đảm bảo mọi file yêu cầu ký đều thuộc về userId hiện tại
        for (String docId : request.getDocumentIds()) {
            DocumentEntity doc = documentRepository.findById(docId)
                    .orElseThrow(() -> new IllegalArgumentException("Document not found: " + docId));
            if (!doc.getUserId().equals(userId)) {
                throw new IllegalArgumentException("Unauthorized access to document: " + docId);
            }
        }

        // 2. Mã hóa mã PIN người dùng bằng RSA-OAEP bằng Public Key của Core Service
        String encryptedPin = pinEncryptionService.encryptPin(request.getPin());

        // 3. Khởi tạo message truyền tin qua RabbitMQ
        SigningMessage message = new SigningMessage(
                traceId, userId, request.getDocumentIds(), encryptedPin, Instant.now());

        // 4. Tạo bản ghi Job ký mới vào MongoDB với trạng thái PENDING
        SigningJob job = new SigningJob();
        job.setTraceId(traceId);
        job.setUserId(userId);
        job.setDocumentIds(request.getDocumentIds());
        job.setStatus("PENDING");
        job.setRequestedAt(Instant.now());
        signingJobRepository.save(job);

        // 5. Publish thông điệp vào RabbitMQ Queue để Core Service tiêu thụ bất đồng bộ
        rabbitTemplate.convertAndSend(signingQueue, message);

        // Ghi nhận log vết thông tin
        StructuredLogger.log(log, "INFO", traceId, userId, "SIGN_REQUEST_RECEIVED",
                "Sign request received and queued", null);
        StructuredLogger.log(log, "INFO", traceId, userId, "MQ_PUBLISHED",
                "Message published to RabbitMQ queue: " + signingQueue, null);

        // 6. Lưu tạm trạng thái PENDING lên Redis với hạn sống 5 phút hỗ trợ việc Polling phản hồi nhanh
        cacheService.cacheJobStatus(traceId, "PENDING", null, Duration.ofMinutes(5));

        Map<String, Object> response = new HashMap<>();
        response.put("traceId", traceId);
        response.put("status", "PENDING");
        return response;
    }

    /**
     * API Polling kiểm tra trạng thái tiến trình ký số của một traceId.
     * Thực hiện đọc Redis Cache trước để tăng hiệu năng, chỉ truy vấn MongoDB khi cache bị lỡ (cache miss).
     */
    public Map<String, Object> getSigningStatus(String userId, String traceId) {
        // 1. Đọc dữ liệu trạng thái từ Redis Cache
        String cached = cacheService.getJobCache(traceId);
        if (cached != null) {
            return buildStatusResponse(traceId, cached, userId);
        }

        // 2. Cache miss: Truy vấn trực tiếp từ MongoDB
        SigningJob job = signingJobRepository.findByTraceId(traceId)
                .orElseThrow(() -> new IllegalArgumentException("Job not found: " + traceId));

        // Đảm bảo quyền riêng tư: chỉ chủ sở hữu Job mới được xem thông tin
        if (!job.getUserId().equals(userId)) {
            throw new IllegalArgumentException("Unauthorized access to job");
        }

        // Phân tích trạng thái để cập nhật ngược lại vào Redis Cache phục vụ các lượt polling sau
        String cacheValue = job.getStatus();
        if ("COMPLETED".equals(job.getStatus()) && job.getSignedFilePaths() != null && !job.getSignedFilePaths().isEmpty()) {
            cacheValue = job.getStatus() + "|" + String.join(",", job.getSignedFilePaths());
        }
        cacheService.cacheJobStatus(traceId, job.getStatus(),
                job.getSignedFilePaths() != null && !job.getSignedFilePaths().isEmpty()
                        ? String.join(",", job.getSignedFilePaths()) : null,
                Duration.ofMinutes(5));

        Map<String, Object> response = new HashMap<>();
        response.put("traceId", job.getTraceId());
        response.put("status", job.getStatus());
        response.put("errorMessage", job.getErrorMessage());
        response.put("signedFilePaths", job.getSignedFilePaths());
        response.put("completedAt", job.getCompletedAt());
        return response;
    }

    /**
     * Định dạng cấu trúc JSON phản hồi từ dữ liệu thô đọc được trong Redis Cache
     */
    private Map<String, Object> buildStatusResponse(String traceId, String cached, String userId) {
        Map<String, Object> response = new HashMap<>();
        response.put("traceId", traceId);

        if (cached.contains("|")) {
            String[] parts = cached.split("\\|", 2);
            response.put("status", parts[0]);
            if (parts.length > 1) {
                if ("COMPLETED".equals(parts[0])) {
                    response.put("signedFilePaths", List.of(parts[1].split(",")));
                } else if ("FAILED".equals(parts[0])) {
                    response.put("errorMessage", parts[1]);
                }
            }
        } else if (cached.contains(":")) {
            String[] parts = cached.split(":", 2);
            response.put("status", parts[0]);
            if (parts.length > 1) {
                response.put("signedFilePaths", List.of(parts[1].split(",")));
            }
        } else {
            response.put("status", cached);
        }
        return response;
    }

    /**
     * Xử lý tải xuống tài liệu đã ký số từ MinIO Object Storage.
     */
    public byte[] downloadSignedDocument(String userId, String documentId) throws Exception {
        // 1. Kiểm tra tài liệu trong MongoDB
        DocumentEntity doc = documentRepository.findById(documentId)
                .orElseThrow(() -> new IllegalArgumentException("Document not found"));

        // Xác thực quyền sở hữu tài liệu
        if (!doc.getUserId().equals(userId)) {
            throw new IllegalArgumentException("Unauthorized");
        }
        
        // Đảm bảo tài liệu đã ở trạng thái ký thành công SIGNED
        if (!"SIGNED".equals(doc.getStatus()) || doc.getSignedMinioPath() == null) {
            throw new IllegalStateException("Document is not signed yet");
        }

        // Cắt bỏ tiền tố bucket để lấy đúng tên object trong MinIO
        String path = doc.getSignedMinioPath();
        if (path.startsWith("signed-documents/")) {
            path = path.substring("signed-documents/".length());
        }
        
        // 2. Kết nối MinIO và tải file PDF đã ký trả về luồng byte gửi lại cho trình duyệt client
        return minIOStorageService.downloadFile("signed-documents", path);
    }
}
