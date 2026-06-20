package com.dss.api.repository;

import com.dss.api.model.Certificate;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.Optional;

public interface CertificateRepository extends MongoRepository<Certificate, String> {

    Optional<Certificate> findByUserIdAndStatus(String userId, String status);
}
