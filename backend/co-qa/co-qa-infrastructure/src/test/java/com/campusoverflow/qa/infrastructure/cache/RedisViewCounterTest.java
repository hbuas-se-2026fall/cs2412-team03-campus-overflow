package com.campusoverflow.qa.infrastructure.cache;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;

class RedisViewCounterTest {

    @SuppressWarnings("unchecked")
    private final HashOperations<String, Object, Object> hash = mock(HashOperations.class);
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final RedisViewCounter counter = new RedisViewCounter(redis, jdbc);

    private String captureFlushingKey() {
        ArgumentCaptor<String> key = ArgumentCaptor.forClass(String.class);
        verify(redis).rename(eq(RedisViewCounter.PENDING), key.capture());
        return key.getValue();
    }

    @Test
    void emptyPendingHashDoesNothing() {
        when(redis.hasKey(RedisViewCounter.PENDING)).thenReturn(false);

        counter.flush();

        verify(redis, never()).rename(anyString(), anyString());
    }

    @Test
    void successfulFlushDeletesTemporaryKey() {
        when(redis.hasKey(RedisViewCounter.PENDING)).thenReturn(true);
        when(redis.opsForHash()).thenReturn(hash);
        Map<Object, Object> entries = new LinkedHashMap<>();
        entries.put("42", "7");
        when(hash.entries(anyString())).thenReturn(entries);

        counter.flush();

        String flushing = captureFlushingKey();
        verify(jdbc).batchUpdate(anyString(), any(java.util.List.class));
        verify(redis).delete(flushing);
    }

    @Test
    void failedDatabaseWriteStillDiscardsTemporaryKey() {
        when(redis.hasKey(RedisViewCounter.PENDING)).thenReturn(true);
        when(redis.opsForHash()).thenReturn(hash);
        Map<Object, Object> entries = new LinkedHashMap<>();
        entries.put("42", "7");
        when(hash.entries(anyString())).thenReturn(entries);
        doThrow(new RuntimeException("db down")).when(jdbc).batchUpdate(anyString(), any(java.util.List.class));

        counter.flush();

        String flushing = captureFlushingKey();
        assertThat(flushing).startsWith(RedisViewCounter.PENDING + ":");
        verify(redis).delete(flushing);
    }

    @Test
    void corruptCounterValueDoesNotLeakTemporaryKey() {
        when(redis.hasKey(RedisViewCounter.PENDING)).thenReturn(true);
        when(redis.opsForHash()).thenReturn(hash);
        Map<Object, Object> entries = new LinkedHashMap<>();
        entries.put("42", "not-a-number");
        when(hash.entries(anyString())).thenReturn(entries);

        counter.flush();

        String flushing = captureFlushingKey();
        verify(redis).delete(flushing);
    }
}
