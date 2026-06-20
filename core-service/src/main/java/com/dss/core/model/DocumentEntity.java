package com.dss.core.model;

import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

@Data
@Document(collection = "documents")
public class DocumentEntity {

    @Id
    private String id;
    private String userId;
    private String originalFileName;
    private String minioPath;
    private Instant uploadedAt;
    private String status;
    private String signedMinioPath;
    private Instant signedAt;
}
