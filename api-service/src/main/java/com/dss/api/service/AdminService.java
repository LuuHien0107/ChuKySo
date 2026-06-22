package com.dss.api.service;

import com.dss.api.model.DocumentEntity;
import com.dss.api.model.Role;
import com.dss.api.model.SigningJob;
import com.dss.api.model.User;
import com.dss.api.repository.DocumentRepository;
import com.dss.api.repository.SigningJobRepository;
import com.dss.api.repository.UserRepository;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class AdminService {

    private final UserRepository userRepository;
    private final DocumentRepository documentRepository;
    private final SigningJobRepository signingJobRepository;

    public AdminService(UserRepository userRepository,
                        DocumentRepository documentRepository,
                        SigningJobRepository signingJobRepository) {
        this.userRepository = userRepository;
        this.documentRepository = documentRepository;
        this.signingJobRepository = signingJobRepository;
    }

    public List<Map<String, Object>> listUsers() {
        return userRepository.findAll().stream()
                .map(this::toUserSummary)
                .collect(Collectors.toList());
    }

    public Map<String, Object> lockUser(String adminId, String targetUserId) {
        User target = findUserOrThrow(targetUserId);
        validateCanModify(adminId, target);
        if (target.isLocked()) {
            throw new IllegalStateException("Tài khoản đã bị khóa");
        }
        target.setLocked(true);
        userRepository.save(target);
        return toUserSummary(target);
    }

    public Map<String, Object> unlockUser(String adminId, String targetUserId) {
        User target = findUserOrThrow(targetUserId);
        validateCanModify(adminId, target);
        if (!target.isLocked()) {
            throw new IllegalStateException("Tài khoản không ở trạng thái khóa");
        }
        target.setLocked(false);
        userRepository.save(target);
        return toUserSummary(target);
    }

    public List<Map<String, Object>> listUserDocuments(String userId) {
        findUserOrThrow(userId);
        return documentRepository.findByUserIdOrderByUploadedAtDesc(userId).stream()
                .map(this::toDocumentSummary)
                .collect(Collectors.toList());
    }

    public List<Map<String, Object>> listSigningLogs() {
        Map<String, String> usernames = userRepository.findAll().stream()
                .collect(Collectors.toMap(User::getId, User::getUsername));

        return signingJobRepository.findAllByOrderByRequestedAtDesc().stream()
                .map(job -> toSigningLog(job, usernames.get(job.getUserId())))
                .collect(Collectors.toList());
    }

    private User findUserOrThrow(String userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy người dùng"));
    }

    private void validateCanModify(String adminId, User target) {
        if (target.getId().equals(adminId)) {
            throw new IllegalArgumentException("Không thể khóa/mở khóa tài khoản của chính bạn");
        }
        if (target.getRole() == Role.ADMIN) {
            throw new IllegalArgumentException("Không thể khóa/mở khóa tài khoản quản trị viên");
        }
    }

    private Map<String, Object> toUserSummary(User user) {
        Map<String, Object> map = new HashMap<>();
        map.put("id", user.getId());
        map.put("username", user.getUsername());
        map.put("email", user.getEmail());
        map.put("role", user.getRole() != null ? user.getRole().name() : Role.USER.name());
        map.put("locked", user.isLocked());
        map.put("createdAt", user.getCreatedAt());
        long docCount = documentRepository.findByUserIdOrderByUploadedAtDesc(user.getId()).size();
        map.put("documentCount", docCount);
        return map;
    }

    private Map<String, Object> toDocumentSummary(DocumentEntity doc) {
        Map<String, Object> map = new HashMap<>();
        map.put("id", doc.getId());
        map.put("userId", doc.getUserId());
        map.put("originalFileName", doc.getOriginalFileName());
        map.put("status", doc.getStatus());
        map.put("uploadedAt", doc.getUploadedAt());
        map.put("signedAt", doc.getSignedAt());
        return map;
    }

    private Map<String, Object> toSigningLog(SigningJob job, String username) {
        Map<String, Object> map = new HashMap<>();
        map.put("id", job.getId());
        map.put("traceId", job.getTraceId());
        map.put("userId", job.getUserId());
        map.put("username", username != null ? username : "unknown");
        map.put("documentIds", job.getDocumentIds());
        map.put("status", job.getStatus());
        map.put("errorMessage", job.getErrorMessage());
        map.put("requestedAt", job.getRequestedAt());
        map.put("completedAt", job.getCompletedAt());
        return map;
    }
}
