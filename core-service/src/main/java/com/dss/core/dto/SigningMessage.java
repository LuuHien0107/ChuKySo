package com.dss.core.dto;

import lombok.Data;

import java.time.Instant;
import java.util.List;

@Data
public class SigningMessage {

    private String traceId;
    private String userId;
    private List<String> documentIds;
    private String encryptedPin;
    private Instant requestedAt;
}
