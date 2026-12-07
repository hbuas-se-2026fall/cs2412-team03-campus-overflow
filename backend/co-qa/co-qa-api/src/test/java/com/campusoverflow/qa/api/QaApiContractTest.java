package com.campusoverflow.qa.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.campusoverflow.qa.api.event.AnswerAcceptedEvent;
import com.campusoverflow.qa.api.event.AnswerEndorsedEvent;
import com.campusoverflow.qa.api.event.AnswerSubmittedEvent;
import com.campusoverflow.qa.api.event.CommentPostedEvent;
import com.campusoverflow.qa.api.event.ContentDeletedEvent;
import com.campusoverflow.qa.api.event.QuestionEditedEvent;
import com.campusoverflow.qa.api.event.QuestionPostedEvent;
import com.campusoverflow.qa.api.event.VoteCastEvent;
import com.campusoverflow.shared.event.IntegrationEvent;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Q&amp;A 模块对外契约（api）：跨模块事件与查询端口。
 *
 * <p>这些事件是模块间唯一的通信方式，字段变动会波及声望、通知、搜索三方消费者。
 * 这里把每个事件的 eventId / occurredAt / 关键业务字段钉一遍，
 * 防止重构时悄悄改签名而下游编译不过或语义错位。
 */
class QaApiContractTest {

    private static final Instant NOW = Instant.parse("2026-11-10T08:00:00Z");

    @Test
    void questionRefCarriesAuthorAndCourse() {
        var r = new QuestionRef(7L, 42L, 5L, "如何配置 Redis 缓存", 88L, false);

        assertThat(r.id()).isEqualTo(7L);
        assertThat(r.authorId()).isEqualTo(42L);
        assertThat(r.courseId()).isEqualTo(5L);
        assertThat(r.title()).isEqualTo("如何配置 Redis 缓存");
        assertThat(r.acceptedAnswerId()).isEqualTo(88L);
        assertThat(r.deleted()).isFalse();
    }

    /** 问题可以不属于任何课程（courseId 为 null），这是自由提问的正常情况。 */
    @Test
    void questionRefAllowsNullCourse() {
        assertThat(new QuestionRef(7L, 42L, null, "自由提问的问题标题", null, false).courseId()).isNull();
    }

    /** 所有事件都实现 IntegrationEvent，消费者靠这个接口统一订阅。 */
    @Test
    void everyEventImplementsIntegrationEvent() {
        List<IntegrationEvent> events = List.of(
                new QuestionPostedEvent("e1", NOW, 7L, 42L, 5L, "标题", "正文", List.of("redis")),
                new QuestionEditedEvent("e2", NOW, 7L, "新标题", "新正文", List.of("java")),
                new AnswerSubmittedEvent("e3", NOW, 88L, 7L, 42L, 43L, "问题标题"),
                new AnswerAcceptedEvent("e4", NOW, 88L, 7L, 42L, 43L, 43L, "问题标题"),
                new AnswerEndorsedEvent("e5", NOW, 88L, 7L, 42L, 9L, "问题标题"),
                new CommentPostedEvent("e6", NOW, 55L, 7L, 42L, "评论内容"),
                new VoteCastEvent("e7", NOW, "QUESTION", 7L, 42L, 43L, 7L, 0, 1),
                new ContentDeletedEvent("e8", NOW, "QUESTION", 7L, 7L));

        assertThat(events).hasSize(8).allSatisfy(e -> assertThat(e).isNotNull());
        assertThat(events.stream().map(IntegrationEvent::eventId).toList())
                .containsExactly("e1", "e2", "e3", "e4", "e5", "e6", "e7", "e8");
    }

    /** 事件是同内容的纯值对象：幂等消费靠 equals 判重。 */
    @Test
    void eventsAreValueObjects() {
        var a = new AnswerSubmittedEvent("e3", NOW, 88L, 7L, 42L, 43L, "问题标题");
        var b = new AnswerSubmittedEvent("e3", NOW, 88L, 7L, 42L, 43L, "问题标题");

        assertThat(a).isEqualTo(b).hasSameHashCodeAs(b);
    }

    /** 投票事件要同时带旧值和新值，声望模块靠差值算加减分。 */
    @Test
    void voteEventCarriesOldAndNewValue() {
        var e = new VoteCastEvent("e7", NOW, "ANSWER", 88L, 42L, 43L, 7L, 1, -1);

        assertThat(e.oldValue()).isEqualTo(1);
        assertThat(e.newValue()).isEqualTo(-1);
        assertThat(e.targetType()).isEqualTo("ANSWER");
        assertThat(e.targetAuthorId()).isEqualTo(42L);
        assertThat(e.voterId()).isEqualTo(43L);
    }

    /** 采纳事件要能区分「回答作者」和「采纳人」，否则声望加错人。 */
    @Test
    void answerAcceptedDistinguishesAuthorFromAccepter() {
        var e = new AnswerAcceptedEvent("e4", NOW, 88L, 7L, 42L, 43L, 43L, "问题标题");

        assertThat(e.answerAuthorId()).isEqualTo(42L);
        assertThat(e.questionAuthorId()).isEqualTo(43L);
        assertThat(e.acceptedById()).isEqualTo(43L);
    }

    @Test
    void questionPostedEventCarriesTags() {
        var e = new QuestionPostedEvent("e1", NOW, 7L, 42L, 5L, "标题", "正文", List.of("redis", "缓存"));

        assertThat(e.tags()).containsExactly("redis", "缓存");
        assertThat(e.courseId()).isEqualTo(5L);
    }

    @Test
    void qaQueryApiExposesAPort() {
        assertThat(QaQueryApi.class.getDeclaredMethods()).isNotEmpty();
    }
}
