package com.dss.core.model;

import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

@Data
@Document(collection = "certificates")
public class Certificate {

    @Id
    private String id;
    private String userId;
    private String publicKey;
    private String encryptedPrivateKey;
    private String salt;
    private String algorithm;
    private Instant createdAt;
    private String status;
}
