package com.campusoverflow.identity.infrastructure.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

/**
 * 登录限流（固定窗口计数）：阈值边界、窗口不续期、按账号隔离、脏数据处理。
 *
 * <p>#178 已经在 co-bootstrap 里覆盖过一轮边界；这里补的是<b>基础设施实现本身</b>的
 * 健壮性——尤其是「计数器值不是合法整数」时的行为，那才是线上会出事的场景：
 * Redis 里残留了脏数据，用户会被永久锁在门外。
 */
class RedisLoginThrottleTest {

    private static final String USER = "230593641";
    private static final String KEY = "id:login-fail:" + USER;

    private StringRedisTemplate redis;
    private ValueOperations<String, String> ops;
    private RedisLoginThrottle throttle;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        redis = mock(StringRedisTemplate.class);
        ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        throttle = new RedisLoginThrottle(redis, 5);
    }

    @Test
    void blocksOnlyFromTheConfiguredThreshold() {
        when(ops.get(KEY)).thenReturn("4");
        assertThat(throttle.isBlocked(USER)).isFalse();

        when(ops.get(KEY)).thenReturn("5");
        assertThat(throttle.isBlocked(USER)).isTrue();

        when(ops.get(KEY)).thenReturn("6");
        assertThat(throttle.isBlocked(USER)).isTrue();
    }

    @Test
    void absentCounterDoesNotBlock() {
        when(ops.get(KEY)).thenReturn(null);

        assertThat(throttle.isBlocked(USER)).isFalse();
    }

    /** 首次失败才设置 TTL：后续失败不应把窗口往后推，否则固定窗口会变成滑动窗口。 */
    @Test
    void onlyTheFirstFailureStartsTheWindow() {
        when(ops.increment(KEY)).thenReturn(1L);

        throttle.recordFailure(USER);

        verify(redis).expire(KEY, Duration.ofMinutes(1));
    }

    @Test
    void laterFailuresDoNotExtendTheWindow() {
        when(ops.increment(KEY)).thenReturn(2L, 3L, 4L, 5L);

        throttle.recordFailure(USER);
        throttle.recordFailure(USER);
        throttle.recordFailure(USER);
        throttle.recordFailure(USER);

        // 只有 count == 1 才起窗口；这四次都不该再设 TTL，否则固定窗口会滑成滑动窗口
        verify(redis, never()).expire(anyString(), eq(Duration.ofMinutes(1)));
    }

    /** INCR 返回 null（连接异常等）时不能崩，也不能凭空设 TTL。 */
    @Test
    void nullIncrementDoesNotBreakOrSetTtl() {
        when(ops.increment(KEY)).thenReturn(null);

        throttle.recordFailure(USER);

        verify(redis, never()).expire(anyString(), eq(Duration.ofMinutes(1)));
    }

    @Test
    void resetDeletesOnlyThatUsersKey() {
        throttle.reset(USER);

        verify(redis).delete(KEY);
        verify(redis, never()).delete("id:login-fail:other-user");
    }

    @Test
    void differentUsersUseDifferentKeys() {
        when(ops.get("id:login-fail:100000001")).thenReturn("5");
        when(ops.get(KEY)).thenReturn(null);

        assertThat(throttle.isBlocked("100000001")).isTrue();
        assertThat(throttle.isBlocked(USER)).isFalse();
    }

    /**
     * 记录当前行为：计数器里若是非数字脏数据，Integer.parseInt 会抛
     * NumberFormatException，直接冒到登录接口（500）。
     *
     * <p>这是真实的运维风险——Redis 被手工改过、或换了 key 前缀但没清旧数据时就会发生。
     * 这里把现状钉住；是否要「脏数据视为未锁定并告警」是产品决策，需单独讨论。
     */
    @Test
    void nonNumericCounterCurrentlyBlowsUp() {
        when(ops.get(KEY)).thenReturn("not-a-number");

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> throttle.isBlocked(USER))
                .isInstanceOf(NumberFormatException.class);
    }
}
