package com.campusoverflow.qa.infrastructure.cache;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.campusoverflow.qa.application.query.AuthorView;
import com.campusoverflow.qa.application.query.QuestionSummaryView;
import com.campusoverflow.shared.page.PageRequest;
import com.campusoverflow.shared.page.PageResult;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.module.SimpleModule;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class RedisQuestionListCacheTest {

    @SuppressWarnings("unchecked")
    private final ValueOperations<String, String> valueOps = mock(ValueOperations.class);
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    /** 与 Spring Boot 生产配置等价：Instant 以 ISO-8601 字符串读写。 */
    private static ObjectMapper newMapper() {
        SimpleModule module = new SimpleModule();
        module.addSerializer(Instant.class, new JsonSerializer<Instant>() {
            @Override
            public void serialize(Instant value, JsonGenerator gen, SerializerProvider serializers)
                    throws IOException {
                gen.writeString(value.toString());
            }
        });
        module.addDeserializer(Instant.class, new JsonDeserializer<Instant>() {
            @Override
            public Instant deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
                return Instant.parse(p.getText());
            }
        });
        return new ObjectMapper().registerModule(module);
    }

    private final ObjectMapper mapper = newMapper();;
    private final RedisQuestionListCache cache = new RedisQuestionListCache(redis, mapper);

    private static final PageRequest PAGE = new PageRequest(2, 20);
    private static final QuestionSummaryView VIEW = new QuestionSummaryView(1L, "标题", "摘要", List.of("java"),
            10L, new AuthorView(7L, "小明", "STUDENT", true), 3, 1, 9, false,
            Instant.parse("2026-12-01T00:00:00Z"));

    {
        when(redis.opsForValue()).thenReturn(valueOps);
    }

    @AfterEach
    void clearTransactionState() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void getReturnsEmptyWhenRedisHasNoEntry() {
        when(valueOps.get(anyString())).thenReturn(null);
        assertThat(cache.get(10L, PAGE)).isEmpty();
    }

    @Test
    void getReturnsParsedPageWhenEntryExists() {
        PageResult<QuestionSummaryView> stored = new PageResult<>(List.of(VIEW), 21, 2, 20);
        String json;
        try {
            json = mapper.writeValueAsString(stored);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        when(valueOps.get(anyString())).thenReturn(json);

        PageResult<QuestionSummaryView> actual = cache.get(10L, PAGE).orElseThrow();

        assertThat(actual.total()).isEqualTo(21);
        assertThat(actual.items()).singleElement().satisfies(v -> {
            assertThat(v.id()).isEqualTo(1L);
            assertThat(v.title()).isEqualTo("标题");
            assertThat(v.author().displayName()).isEqualTo("小明");
        });
    }

    @Test
    void corruptedCacheEntryDegradesToMissInsteadOfThrowing() {
        when(valueOps.get(anyString())).thenReturn("{not-json");
        assertThat(cache.get(10L, PAGE)).isEmpty();
    }

    @Test
    void redisFailureOnReadDegradesToMiss() {
        when(valueOps.get(anyString())).thenThrow(new RuntimeException("redis down"));
        assertThat(cache.get(10L, PAGE)).isEmpty();
    }

    @Test
    void putWritesKeyContainingGenerationCourseAndPaging() {
        when(valueOps.get("qa:list:gen")).thenReturn("7");

        cache.put(10L, PAGE, new PageResult<>(List.of(VIEW), 21, 2, 20));

        ArgumentCaptor<String> key = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Duration> ttl = ArgumentCaptor.forClass(Duration.class);
        verify(valueOps).set(key.capture(), anyString(), ttl.capture());
        assertThat(key.getValue()).isEqualTo("qa:list:7:10:2:20");
        // TTL 抖动区间 60~74 秒，用于防止大批 key 同时过期造成雪崩
        assertThat(ttl.getValue().getSeconds()).isBetween(60L, 74L);
    }

    @Test
    void putUsesAllMarkerWhenCourseIsNull() {
        when(valueOps.get("qa:list:gen")).thenReturn(null);

        cache.put(null, PAGE, PageResult.empty(2, 20));

        ArgumentCaptor<String> key = ArgumentCaptor.forClass(String.class);
        verify(valueOps).set(key.capture(), anyString(), any(Duration.class));
        assertThat(key.getValue()).isEqualTo("qa:list:0:all:2:20");
    }

    @Test
    void putSwallowsSerializationFailure() throws Exception {
    // #202 版用 mock mapper；底稿用真实 mapper，改用局部 mock mapper 复现同一场景。
    ObjectMapper failingMapper = mock(ObjectMapper.class);
    RedisQuestionListCache failingCache = new RedisQuestionListCache(redis, failingMapper);
        PageResult<QuestionSummaryView> value = new PageResult<>(List.of(), 0, 2, 20);
        when(valueOps.get("qa:list:gen")).thenReturn("1");
        when(failingMapper.writeValueAsString(value)).thenThrow(new RuntimeException("bad json"));

        assertThatCode(() -> failingCache.put(7L, PAGE, value)).doesNotThrowAnyException();
        verify(valueOps, never()).set(any(), any(), any(Duration.class));
    }

    @Test
    void invalidateOutsideTransactionBumpsGenerationImmediately() {
        cache.invalidateAll();
        verify(valueOps).increment("qa:list:gen");
    }

    @Test
    void invalidateInsideTransactionDefersBumpUntilAfterCommit() {
        TransactionSynchronizationManager.initSynchronization();

        cache.invalidateAll();

        // 事务未提交时不得失效，否则并发读会把提交前的旧数据写回缓存
        verify(valueOps, never()).increment(anyString());
        List<TransactionSynchronization> syncs = TransactionSynchronizationManager.getSynchronizations();
        assertThat(syncs).hasSize(1);

        syncs.get(0).afterCommit();

        verify(valueOps).increment("qa:list:gen");
    }

    @Test
    void generationBumpFailureIsLoggedNotPropagated() {
        doThrow(new RuntimeException("redis down")).when(valueOps).increment(anyString());
        cache.invalidateAll();
        verify(valueOps).increment(eq("qa:list:gen"));
    }

@Test
    void getUsesAllAndZeroGenerationWhenCourseAndGenMissing() {
        when(valueOps.get("qa:list:gen")).thenReturn(null);
        when(valueOps.get("qa:list:0:all:2:20")).thenReturn(null);

        assertThat(cache.get(null, PAGE)).isEmpty();
    }

@Test
    void putWritesSerializedValueWithJitteredTtl() throws Exception {
    // #202 版用 mock mapper；底稿用真实 mapper，改用局部 mock mapper 复现同一场景。
    ObjectMapper mockMapper = mock(ObjectMapper.class);
    RedisQuestionListCache mockCache = new RedisQuestionListCache(redis, mockMapper);
        PageResult<QuestionSummaryView> value = new PageResult<>(List.of(), 0, 2, 20);
        when(valueOps.get("qa:list:gen")).thenReturn("1");
        when(mockMapper.writeValueAsString(value)).thenReturn("json");

        mockCache.put(7L, PAGE, value);

        ArgumentCaptor<Duration> ttl = ArgumentCaptor.forClass(Duration.class);
        verify(valueOps).set(eq("qa:list:1:7:2:20"), eq("json"), ttl.capture());
        assertThat(ttl.getValue()).isBetween(Duration.ofSeconds(60), Duration.ofSeconds(75));
    }

@Test
    void invalidateAllSwallowsRedisFailure() {
        when(valueOps.increment("qa:list:gen")).thenThrow(new RuntimeException("redis down"));

        assertThatCode(() -> cache.invalidateAll()).doesNotThrowAnyException();
    }
}
