package com.campusoverflow.reputation.infrastructure.leaderboard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.campusoverflow.reputation.application.LeaderboardPeriod;
import com.campusoverflow.reputation.application.LeaderboardStore;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.data.redis.core.ZSetOperations.TypedTuple;

/**
 * Redis 排行榜存储：周期键命名、ZINCRBY 维护、TTL 不被续期、非正 limit 不做无界扫描。
 *
 * <p>用 mock 而不是真 Redis：这里要验的是「发出了哪些命令、参数是什么」，
 * 真容器测不出「有没有多发一次 expire」。
 */
class RedisLeaderboardStoreTest {

    private static final Instant AT = Instant.parse("2026-10-08T02:00:00Z"); // 2026-W41
    private static final long USER = 42L;

    private StringRedisTemplate redis;
    private ZSetOperations<String, String> zset;
    private RedisLeaderboardStore store;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        redis = mock(StringRedisTemplate.class);
        zset = mock(ZSetOperations.class);
        when(redis.opsForZSet()).thenReturn(zset);
        store = new RedisLeaderboardStore(redis);
    }

    @Test
    void incrementTouchesAllThreePeriodKeys() {
        store.increment(USER, 15, AT);

        verify(zset).incrementScore("lb:week:2026-W41", "42", 15);
        verify(zset).incrementScore("lb:month:2026-10", "42", 15);
        verify(zset).incrementScore("lb:term:2026-FALL", "42", 15);
    }

    /** 首次加分（key 还不存在，TTL = -2）时必须设置过期时间，否则历史周期键永远不释放。 */
    @Test
    void firstIncrementSetsTtlOnAllPeriods() {
        when(redis.getExpire(anyString())).thenReturn(-2L); // key 不存在

        store.increment(USER, 15, AT);

        verify(redis).expire("lb:week:2026-W41", Duration.ofDays(15));
        verify(redis).expire("lb:month:2026-10", Duration.ofDays(40));
        verify(redis).expire("lb:term:2026-FALL", Duration.ofDays(200));
    }

    /** key 已存在但没有 TTL（-1）同样要补设，否则这个键会永久驻留。 */
    @Test
    void friendlessKeyWithoutTtlGetsOneRepaired() {
        when(redis.getExpire(anyString())).thenReturn(-1L);

        store.increment(USER, 15, AT);

        verify(redis).expire("lb:week:2026-W41", Duration.ofDays(15));
    }

    /**
     * 关键回归：key 已有 TTL 时不能再 expire。
     * 每次都续期的话，「只要有人一直在加分，这个周期键就永不过期」，
     * 历史周期（2026-W41、2026-10 …）会在 Redis 里无限堆积。
     */
    @Test
    void existingTtlIsNotExtendedOnEveryIncrement() {
        when(redis.getExpire(anyString())).thenReturn(1_000_000L); // 还有富余 TTL

        store.increment(USER, 15, AT);
        store.increment(USER, 5, AT);
        store.increment(USER, -3, AT);

        verify(redis, never()).expire(anyString(), any(Duration.class));
        verify(zset, times(3)).incrementScore(eq("lb:week:2026-W41"), eq("42"), anyDouble());
    }

    @Test
    void topReadsOnlyRequestedRangeFromThePeriodKey() {
        when(zset.reverseRangeWithScores("lb:week:2026-W41", 0, 1L))
                .thenReturn(tuples(tuple("7", 150.0), tuple("8", 90.0)));

        List<LeaderboardStore.Entry> top = store.top(LeaderboardPeriod.WEEK, AT, 2);

        assertThat(top).containsExactly(
                new LeaderboardStore.Entry(7, 150),
                new LeaderboardStore.Entry(8, 90));
        verify(zset).reverseRangeWithScores("lb:week:2026-W41", 0, 1L);
    }

    /**
     * 关键回归：limit = 0 时若直接算 limit-1 会变成 ZRANGE key 0 -1，
     * 而 Redis 里 -1 表示「最后一个元素」——等于把这个周期的全部用户取出来。
     * 必须提前返回空，根本不查 Redis。
     */
    @Test
    void nonPositiveLimitDoesNotScanTheWholeSortedSet() {
        assertThat(store.top(LeaderboardPeriod.WEEK, AT, 0)).isEmpty();
        assertThat(store.top(LeaderboardPeriod.WEEK, AT, -5)).isEmpty();

        verify(zset, never()).reverseRangeWithScores(anyString(), anyLong(), anyLong());
    }

    @Test
    void emptyOrNullResultBecomesEmptyList() {
        when(zset.reverseRangeWithScores("lb:month:2026-10", 0, 4L)).thenReturn(null);

        assertThat(store.top(LeaderboardPeriod.MONTH, AT, 5)).isEmpty();
    }

    @Test
    void nullMembersAndScoresAreSkippedInsteadOfBlowingUp() {
        when(zset.reverseRangeWithScores("lb:term:2026-FALL", 0, 9L))
                .thenReturn(tuples(tuple(null, 100.0), tuple("5", null), tuple("6", 70.4)));

        List<LeaderboardStore.Entry> top = store.top(LeaderboardPeriod.TERM, AT, 10);

        assertThat(top).containsExactly(new LeaderboardStore.Entry(6, 70)); // Math.round(70.4)
    }

    /** 总榜由账户表提供，不该悄悄去读 Redis 或返回空。 */
    @Test
    void allPeriodIsRejectedBecauseTotalBoardComesFromAccounts() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> store.top(LeaderboardPeriod.ALL, AT, 10))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("总榜不由 Redis 提供");
    }

    // ---------------- helpers ----------------

    private static TypedTuple<String> tuple(String value, Double score) {
        return new TypedTuple<>() {
            @Override
            public String getValue() {
                return value;
            }

            @Override
            public Double getScore() {
                return score;
            }

            @Override
            public int compareTo(TypedTuple<String> o) {
                return 0;
            }
        };
    }

    private static Set<TypedTuple<String>> tuples(TypedTuple<String>... items) {
        return new LinkedHashSet<>(List.of(items));
    }
}
