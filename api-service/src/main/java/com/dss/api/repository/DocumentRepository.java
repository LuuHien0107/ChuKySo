package com.dss.api.repository;

import com.dss.api.model.DocumentEntity;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;

public interface DocumentRepository extends MongoRepository<DocumentEntity, String> {

    List<DocumentEntity> findByUserIdOrderByUploadedAtDesc(String userId);
}
