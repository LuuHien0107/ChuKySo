package com.dss.core.model;

import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Data
@Document(collection = "signing_jobs")
public class SigningJob {

    @Id
    private String id;
    private String traceId;
    private String userId;
    private List<String> documentIds = new ArrayList<>();
    private String status;
    private String errorMessage;
    private List<String> signedFilePaths = new ArrayList<>();
    private Instant requestedAt;
    private Instant completedAt;
}
