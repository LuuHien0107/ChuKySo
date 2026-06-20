package com.dss.core.service;

import io.minio.GetObjectArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.ByteArrayInputStream;
import java.io.InputStream;

@Service
@RequiredArgsConstructor
public class MinIOStorageService {

    private final MinioClient minioClient;

    @Value("${minio.bucket.signed:signed-documents}")
    private String signedBucket;

    public byte[] downloadFile(String bucket, String objectPath) throws Exception {
        try (InputStream stream = minioClient.getObject(
                GetObjectArgs.builder().bucket(bucket).object(objectPath).build())) {
            return stream.readAllBytes();
        }
    }

    public String uploadSignedPdf(String objectPath, byte[] pdfBytes) throws Exception {
        minioClient.putObject(PutObjectArgs.builder()
                .bucket(signedBucket)
                .object(objectPath)
                .stream(new ByteArrayInputStream(pdfBytes), pdfBytes.length, -1)
                .contentType("application/pdf")
                .build());
        return objectPath;
    }

    public String getSignedBucket() {
        return signedBucket;
    }
}
