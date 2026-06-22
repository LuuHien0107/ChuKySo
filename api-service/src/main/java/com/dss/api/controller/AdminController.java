package com.dss.api.controller;

import com.dss.api.service.AdminService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private final AdminService adminService;

    public AdminController(AdminService adminService) {
        this.adminService = adminService;
    }

    @GetMapping("/users")
    public ResponseEntity<List<Map<String, Object>>> listUsers() {
        return ResponseEntity.ok(adminService.listUsers());
    }

    @PutMapping("/users/{id}/lock")
    public ResponseEntity<Map<String, Object>> lockUser(
            @AuthenticationPrincipal String adminId,
            @PathVariable String id) {
        return ResponseEntity.ok(adminService.lockUser(adminId, id));
    }

    @PutMapping("/users/{id}/unlock")
    public ResponseEntity<Map<String, Object>> unlockUser(
            @AuthenticationPrincipal String adminId,
            @PathVariable String id) {
        return ResponseEntity.ok(adminService.unlockUser(adminId, id));
    }

    @GetMapping("/users/{id}/documents")
    public ResponseEntity<List<Map<String, Object>>> listUserDocuments(@PathVariable String id) {
        return ResponseEntity.ok(adminService.listUserDocuments(id));
    }

    @GetMapping("/signing-logs")
    public ResponseEntity<List<Map<String, Object>>> listSigningLogs() {
        return ResponseEntity.ok(adminService.listSigningLogs());
    }
}
