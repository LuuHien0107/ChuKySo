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

    public Map<String, Object> uploadDocument(String userId, MultipartFile file) throws Exception {
        if (file.isEmpty() || !file.getOriginalFilename().toLowerCase().endsWith(".pdf")) {
            throw new IllegalArgumentException("Only PDF files are allowed");
        }

        String minioPath = minIOStorageService.uploadOriginalPdf(userId, file);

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

    public Map<String, Object> requestSign(String userId, SignRequest request) throws Exception {
        String traceId = UUID.randomUUID().toString();

        for (String docId : request.getDocumentIds()) {
            DocumentEntity doc = documentRepository.findById(docId)
                    .orElseThrow(() -> new IllegalArgumentException("Document not found: " + docId));
            if (!doc.getUserId().equals(userId)) {
                throw new IllegalArgumentException("Unauthorized access to document: " + docId);
            }
        }

        String encryptedPin = pinEncryptionService.encryptPin(request.getPin());

        SigningMessage message = new SigningMessage(
                traceId, userId, request.getDocumentIds(), encryptedPin, Instant.now());

        SigningJob job = new SigningJob();
        job.setTraceId(traceId);
        job.setUserId(userId);
        job.setDocumentIds(request.getDocumentIds());
        job.setStatus("PENDING");
        job.setRequestedAt(Instant.now());
        signingJobRepository.save(job);

        rabbitTemplate.convertAndSend(signingQueue, message);

        StructuredLogger.log(log, "INFO", traceId, userId, "SIGN_REQUEST_RECEIVED",
                "Sign request received and queued", null);
        StructuredLogger.log(log, "INFO", traceId, userId, "MQ_PUBLISHED",
                "Message published to RabbitMQ queue: " + signingQueue, null);

        cacheService.cacheJobStatus(traceId, "PENDING", null, Duration.ofMinutes(5));

        Map<String, Object> response = new HashMap<>();
        response.put("traceId", traceId);
        response.put("status", "PENDING");
        return response;
    }

    public Map<String, Object> getSigningStatus(String userId, String traceId) {
        String cached = cacheService.getJobCache(traceId);
        if (cached != null) {
            return buildStatusResponse(traceId, cached, userId);
        }

        SigningJob job = signingJobRepository.findByTraceId(traceId)
                .orElseThrow(() -> new IllegalArgumentException("Job not found: " + traceId));

        if (!job.getUserId().equals(userId)) {
            throw new IllegalArgumentException("Unauthorized access to job");
        }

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

    public byte[] downloadSignedDocument(String userId, String documentId) throws Exception {
        DocumentEntity doc = documentRepository.findById(documentId)
                .orElseThrow(() -> new IllegalArgumentException("Document not found"));

        if (!doc.getUserId().equals(userId)) {
            throw new IllegalArgumentException("Unauthorized");
        }
        if (!"SIGNED".equals(doc.getStatus()) || doc.getSignedMinioPath() == null) {
            throw new IllegalStateException("Document is not signed yet");
        }

        String path = doc.getSignedMinioPath();
        if (path.startsWith("signed-documents/")) {
            path = path.substring("signed-documents/".length());
        }
        return minIOStorageService.downloadFile("signed-documents", path);
    }
}
