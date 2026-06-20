package com.dss.api.service;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;

@Service
public class CacheService {

    private static final String CORE_PUBLIC_KEY = "core:publicKey";

    private final StringRedisTemplate redisTemplate;

    public CacheService(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    public void cacheCertificate(String userId, String publicKey, String algorithm, Duration ttl) {
        String value = publicKey + "|" + algorithm;
        redisTemplate.opsForValue().set("cert:" + userId, value, ttl);
    }

    public String getCorePublicKey() {
        return redisTemplate.opsForValue().get(CORE_PUBLIC_KEY);
    }

    public void cacheJobStatus(String traceId, String status, String signedFileUrl, Duration ttl) {
        String value = status;
        if (signedFileUrl != null) {
            value = status + "|" + signedFileUrl;
        }
        redisTemplate.opsForValue().set("job:" + traceId, value, ttl);
    }

    public String getJobCache(String traceId) {
        return redisTemplate.opsForValue().get("job:" + traceId);
    }
}
