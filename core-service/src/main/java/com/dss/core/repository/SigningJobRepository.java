package com.dss.core.repository;

import com.dss.core.model.SigningJob;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.Optional;

public interface SigningJobRepository extends MongoRepository<SigningJob, String> {

    Optional<SigningJob> findByTraceId(String traceId);
}
