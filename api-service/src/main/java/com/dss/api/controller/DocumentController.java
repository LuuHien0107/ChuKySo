package com.dss.api.controller;

import com.dss.api.dto.SignRequest;
import com.dss.api.service.DocumentService;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/documents")
public class DocumentController {

    private final DocumentService documentService;

    public DocumentController(DocumentService documentService) {
        this.documentService = documentService;
    }

    @PostMapping("/upload")
    public ResponseEntity<Map<String, Object>> upload(
            @AuthenticationPrincipal String userId,
            @RequestParam("file") MultipartFile file) throws Exception {
        return ResponseEntity.ok(documentService.uploadDocument(userId, file));
    }

    @GetMapping
    public ResponseEntity<List<Map<String, Object>>> list(@AuthenticationPrincipal String userId) {
        return ResponseEntity.ok(documentService.listDocuments(userId));
    }

    @PostMapping("/sign")
    public ResponseEntity<Map<String, Object>> sign(
            @AuthenticationPrincipal String userId,
            @Valid @RequestBody SignRequest request) throws Exception {
        return ResponseEntity.ok(documentService.requestSign(userId, request));
    }

    @GetMapping("/status/{traceId}")
    public ResponseEntity<Map<String, Object>> status(
            @AuthenticationPrincipal String userId,
            @PathVariable String traceId) {
        return ResponseEntity.ok(documentService.getSigningStatus(userId, traceId));
    }

    @GetMapping("/{id}/download")
    public ResponseEntity<byte[]> download(
            @AuthenticationPrincipal String userId,
            @PathVariable String id) throws Exception {
        byte[] pdf = documentService.downloadSignedDocument(userId, id);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"signed-document.pdf\"")
                .contentType(MediaType.APPLICATION_PDF)
                .body(pdf);
    }
}
