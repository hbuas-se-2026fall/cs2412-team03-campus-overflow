package com.campusoverflow.reputation.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.campusoverflow.reputation.api.event.BadgeAwardedEvent;
import com.campusoverflow.reputation.api.event.BountyAwardedEvent;
import com.campusoverflow.reputation.api.event.BountyClosedEvent;
import com.campusoverflow.reputation.api.event.BountyOpenedEvent;
import com.campusoverflow.reputation.api.event.ReputationChangedEvent;
import com.campusoverflow.shared.event.IntegrationEvent;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 声望模块对外契约（api）：积分事件与查询端口。
 *
 * <p>这些事件承载的是「用户资产」，字段错了会直接导致积分加错人或退款金额不对。
 * 尤其要钉住：
 * <ul>
 *   <li>ReputationChangedEvent 同时带 delta 和最终值，消费者可任选其一核对；</li>
 *   <li>赏金关闭带退款金额，赏金授予能区分赞助者与获奖者。</li>
 * </ul>
 */
class ReputationApiContractTest {

    private static final Instant NOW = Instant.parse("2026-11-10T08:00:00Z");
    private static final Instant LATER = Instant.parse("2026-11-17T08:00:00Z");

    @Test
    void reputationSummaryCarriesUserIdAndScore() {
        var s = new ReputationSummary(42L, 150);

        assertThat(s.userId()).isEqualTo(42L);
        assertThat(s.reputation()).isEqualTo(150);
    }

    @Test
    void everyEventImplementsIntegrationEvent() {
        List<IntegrationEvent> events = List.of(
                new ReputationChangedEvent("e1", NOW, 42L, 10, 160, "ANSWER_ACCEPTED"),
                new BadgeAwardedEvent("e2", NOW, 42L, "GOLD", "知识达人"),
                new BountyOpenedEvent("e3", NOW, 7L, 7L, 43L, 50, LATER),
                new BountyAwardedEvent("e4", NOW, 7L, 7L, 43L, 42L, 50),
                new BountyClosedEvent("e5", NOW, 7L, 7L, 43L, 50));

        assertThat(events.stream().map(IntegrationEvent::eventId).toList())
                .containsExactly("e1", "e2", "e3", "e4", "e5");
    }

    /** delta 与最终 reputation 并存：消费者可以只信其中一个，也可以互相校验。 */
    @Test
    void reputationChangedCarriesBothDeltaAndFinalValue() {
        var e = new ReputationChangedEvent("e1", NOW, 42L, -5, 145, "DOWNVOTED");

        assertThat(e.userId()).isEqualTo(42L);
        assertThat(e.delta()).isEqualTo(-5);
        assertThat(e.reputation()).isEqualTo(145);
        assertThat(e.reason()).isEqualTo("DOWNVOTED");
    }

    /** 赏金授予要能区分赞助者与获奖者，否则积分会加错人。 */
    @Test
    void bountyAwardedDistinguishesSponsorFromWinner() {
        var e = new BountyAwardedEvent("e4", NOW, 7L, 7L, 43L, 42L, 50);

        assertThat(e.sponsorId()).isEqualTo(43L);
        assertThat(e.winnerId()).isEqualTo(42L);
        assertThat(e.points()).isEqualTo(50);
    }

    /** 赏金过期关闭时带退款积分，赞助者能被正确地退还。 */
    @Test
    void bountyClosedCarriesRefundedPoints() {
        var e = new BountyClosedEvent("e5", NOW, 7L, 7L, 43L, 50);

        assertThat(e.refundedPoints()).isEqualTo(50);
        assertThat(e.sponsorId()).isEqualTo(43L);
    }

    @Test
    void bountyOpenedCarriesExpiry() {
        var e = new BountyOpenedEvent("e3", NOW, 7L, 7L, 43L, 50, LATER);

        assertThat(e.points()).isEqualTo(50);
        assertThat(e.expiresAt()).isEqualTo(LATER);
    }

    @Test
    void eventsAreValueObjects() {
        var a = new BadgeAwardedEvent("e2", NOW, 42L, "GOLD", "知识达人");
        var b = new BadgeAwardedEvent("e2", NOW, 42L, "GOLD", "知识达人");

        assertThat(a).isEqualTo(b).hasSameHashCodeAs(b);
    }

    @Test
    void reputationApiExposesSummaryAndBatchLookup() {
        var names = List.of(ReputationApi.class.getDeclaredMethods()).stream()
                .map(java.lang.reflect.Method::getName)
                .toList();

        assertThat(names).containsExactlyInAnyOrder("summary", "reputations");
    }
}
