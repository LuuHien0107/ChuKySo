package com.dss.api.repository;

import com.dss.api.model.SigningJob;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.Optional;

public interface SigningJobRepository extends MongoRepository<SigningJob, String> {

    Optional<SigningJob> findByTraceId(String traceId);
}
