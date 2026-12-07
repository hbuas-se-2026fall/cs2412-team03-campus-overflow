package com.campusoverflow.reputation.infrastructure.leaderboard;

import com.campusoverflow.reputation.application.LeaderboardPeriod;
import com.campusoverflow.reputation.application.LeaderboardStore;
import com.campusoverflow.reputation.domain.AcademicTerm;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations.TypedTuple;
import org.springframework.stereotype.Component;

/** 排行榜：每个周期一个 ZSET（lb:week:2026-W41 / lb:month:2026-10 / lb:term:2026-FALL），ZINCRBY 维护。 */
@Component
public class RedisLeaderboardStore implements LeaderboardStore {

    private final StringRedisTemplate redis;

    public RedisLeaderboardStore(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public void increment(long userId, int delta, Instant at) {
        String member = String.valueOf(userId);
        incr("lb:week:" + AcademicTerm.weekKey(at), member, delta, Duration.ofDays(15));
        incr("lb:month:" + AcademicTerm.monthKey(at), member, delta, Duration.ofDays(40));
        incr("lb:term:" + AcademicTerm.termKey(at), member, delta, Duration.ofDays(200));
    }

    private void incr(String key, String member, int delta, Duration ttl) {
        redis.opsForZSet().incrementScore(key, member, delta);
        // 只在 key 还没有 TTL 时设置。
        // 每次加分都无条件 expire 会把周期键的存活时间一直往后推：只要有人在加分，
        // 这个周期的 ZSET 就永不过期，历史周期键会在 Redis 里无限堆积。
        // getExpire 返回 -1 表示「key 存在但没有过期时间」。
        Long remaining = redis.getExpire(key);
        if (remaining == null || remaining < 0) {
            redis.expire(key, ttl);
        }
    }

    @Override
    public List<Entry> top(LeaderboardPeriod period, Instant at, int limit) {
        // limit <= 0 必须提前返回：ZRANGE key 0 (limit-1) 在 limit=0 时变成 "ZRANGE key 0 -1"，
        // 而 Redis 里 -1 表示「最后一个元素」，会把这个周期的全部用户都取出来（无界扫描）。
        if (limit <= 0) {
            return List.of();
        }
        String key = switch (period) {
            case WEEK -> "lb:week:" + AcademicTerm.weekKey(at);
            case MONTH -> "lb:month:" + AcademicTerm.monthKey(at);
            case TERM -> "lb:term:" + AcademicTerm.termKey(at);
            case ALL -> throw new IllegalArgumentException("总榜不由 Redis 提供");
        };
        Set<TypedTuple<String>> tuples = redis.opsForZSet().reverseRangeWithScores(key, 0, limit - 1L);
        if (tuples == null) {
            return List.of();
        }
        return tuples.stream()
                .filter(t -> t.getValue() != null && t.getScore() != null)
                .map(t -> new Entry(Long.parseLong(t.getValue()), Math.round(t.getScore())))
                .toList();
    }
}
