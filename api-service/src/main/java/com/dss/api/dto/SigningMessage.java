package com.dss.api.dto;

import java.time.Instant;
import java.util.List;

public class SigningMessage {

    private String traceId;
    private String userId;
    private List<String> documentIds;
    private String encryptedPin;
    private Instant requestedAt;

    public SigningMessage() {
    }

    public SigningMessage(String traceId, String userId, List<String> documentIds,
                          String encryptedPin, Instant requestedAt) {
        this.traceId = traceId;
        this.userId = userId;
        this.documentIds = documentIds;
        this.encryptedPin = encryptedPin;
        this.requestedAt = requestedAt;
    }

    public String getTraceId() { return traceId; }
    public void setTraceId(String traceId) { this.traceId = traceId; }
    public String getUserId() { return userId; }
    public void setUserId(String userId) { this.userId = userId; }
    public List<String> getDocumentIds() { return documentIds; }
    public void setDocumentIds(List<String> documentIds) { this.documentIds = documentIds; }
    public String getEncryptedPin() { return encryptedPin; }
    public void setEncryptedPin(String encryptedPin) { this.encryptedPin = encryptedPin; }
    public Instant getRequestedAt() { return requestedAt; }
    public void setRequestedAt(Instant requestedAt) { this.requestedAt = requestedAt; }
}
