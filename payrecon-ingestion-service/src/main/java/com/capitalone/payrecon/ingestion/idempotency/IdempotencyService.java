package com.capitalone.payrecon.ingestion.idempotency;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;

/**
 * Distributed idempotency filter using Redis SETNX with TTL.
 * Prevents duplicate processing during provider webhook retry storms.
 */
@Service
public class IdempotencyService {

    private final StringRedisTemplate redisTemplate;
    private static final Duration LOCK_TTL = Duration.ofHours(24);
    private static final String KEY_PREFIX = "idemp:";

    public IdempotencyService(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    /**
     * Attempts to acquire an idempotency lock for the given key.
     * @return true if the key is newly acquired (not processed before); false if already processed.
     */
    public boolean acquire(String idempotencyKey, String payloadHash) {
        String redisKey = KEY_PREFIX + idempotencyKey;
        Boolean acquired = redisTemplate.opsForValue()
            .setIfAbsent(redisKey, payloadHash, LOCK_TTL);
        return Boolean.TRUE.equals(acquired);
    }

    public boolean isDuplicate(String idempotencyKey) {
        return Boolean.TRUE.equals(redisTemplate.hasKey(KEY_PREFIX + idempotencyKey));
    }
}
