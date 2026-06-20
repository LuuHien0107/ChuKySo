package com.dss.api.service;

import io.minio.GetObjectArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.util.UUID;

@Service
public class MinIOStorageService {

    private final MinioClient minioClient;
    private final String originalBucket;

    public MinIOStorageService(MinioClient minioClient,
                               @Value("${minio.bucket.original}") String originalBucket) {
        this.minioClient = minioClient;
        this.originalBucket = originalBucket;
    }

    public String uploadOriginalPdf(String userId, MultipartFile file) throws Exception {
        String objectName = userId + "/" + UUID.randomUUID() + ".pdf";
        try (InputStream inputStream = file.getInputStream()) {
            minioClient.putObject(PutObjectArgs.builder()
                    .bucket(originalBucket)
                    .object(objectName)
                    .stream(inputStream, file.getSize(), -1)
                    .contentType("application/pdf")
                    .build());
        }
        return objectName;
    }

    public byte[] downloadFile(String bucket, String objectPath) throws Exception {
        try (InputStream stream = minioClient.getObject(
                GetObjectArgs.builder().bucket(bucket).object(objectPath).build())) {
            return stream.readAllBytes();
        }
    }
}
