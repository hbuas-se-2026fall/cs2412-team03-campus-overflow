package com.campusoverflow.qa.infrastructure.cache;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.campusoverflow.qa.application.query.QuestionSummaryView;
import com.campusoverflow.shared.page.PageRequest;
import com.campusoverflow.shared.page.PageResult;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 列表缓存 Cache-Aside + 代际号失效的契约测试。Redis 与 JSON 序列化全部 mock，
 * 只验证 key 拼装、TTL、异常降级与事务后失效语义。
 */
@ExtendWith(MockitoExtension.class)
class RedisQuestionListCacheTest {

    @Mock private StringRedisTemplate redis;
    @Mock private ValueOperations<String, String> valueOps;
    @Mock private ObjectMapper mapper;

    private RedisQuestionListCache cache;
    private final PageRequest page = new PageRequest(2, 20);

    @BeforeEach
    void setUp() {
        when(redis.opsForValue()).thenReturn(valueOps);
        cache = new RedisQuestionListCache(redis, mapper);
    }

    @Test
    void getReturnsDeserializedPageOnHit() throws Exception {
        PageResult<QuestionSummaryView> expected = new PageResult<>(List.of(), 0, 2, 20);
        when(valueOps.get("qa:list:gen")).thenReturn("3");
        when(valueOps.get("qa:list:3:7:2:20")).thenReturn("{\"items\":[]}");
        when(mapper.readValue(eq("{\"items\":[]}"), any(TypeReference.class))).thenReturn(expected);

        assertThat(cache.get(7L, page)).contains(expected);
    }

    @Test
    void getUsesAllAndZeroGenerationWhenCourseAndGenMissing() {
        when(valueOps.get("qa:list:gen")).thenReturn(null);
        when(valueOps.get("qa:list:0:all:2:20")).thenReturn(null);

        assertThat(cache.get(null, page)).isEmpty();
    }

    @Test
    void getDegradesToEmptyOnRedisFailure() {
        when(valueOps.get("qa:list:gen")).thenThrow(new RuntimeException("redis down"));

        assertThat(cache.get(7L, page)).isEmpty();
    }

    @Test
    void putWritesSerializedValueWithJitteredTtl() throws Exception {
        PageResult<QuestionSummaryView> value = new PageResult<>(List.of(), 0, 2, 20);
        when(valueOps.get("qa:list:gen")).thenReturn("1");
        when(mapper.writeValueAsString(value)).thenReturn("json");

        cache.put(7L, page, value);

        ArgumentCaptor<Duration> ttl = ArgumentCaptor.forClass(Duration.class);
        verify(valueOps).set(eq("qa:list:1:7:2:20"), eq("json"), ttl.capture());
        assertThat(ttl.getValue()).isBetween(Duration.ofSeconds(60), Duration.ofSeconds(75));
    }

    @Test
    void putSwallowsSerializationFailure() throws Exception {
        PageResult<QuestionSummaryView> value = new PageResult<>(List.of(), 0, 2, 20);
        when(valueOps.get("qa:list:gen")).thenReturn("1");
        when(mapper.writeValueAsString(value)).thenThrow(new RuntimeException("bad json"));

        assertThatCode(() -> cache.put(7L, page, value)).doesNotThrowAnyException();
        verify(valueOps, never()).set(any(), any(), any(Duration.class));
    }

    @Test
    void invalidateAllBumpsGenerationImmediatelyWithoutTransaction() {
        cache.invalidateAll();

        verify(valueOps).increment("qa:list:gen");
    }

    @Test
    void invalidateAllSwallowsRedisFailure() {
        when(valueOps.increment("qa:list:gen")).thenThrow(new RuntimeException("redis down"));

        assertThatCode(() -> cache.invalidateAll()).doesNotThrowAnyException();
    }

    @Test
    void invalidateAllDefersBumpUntilAfterCommit() {
        TransactionSynchronizationManager.initSynchronization();
        try {
            cache.invalidateAll();
            verify(valueOps, never()).increment("qa:list:gen");

            for (TransactionSynchronization sync : TransactionSynchronizationManager.getSynchronizations()) {
                sync.afterCommit();
            }
            verify(valueOps).increment("qa:list:gen");
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }
}
