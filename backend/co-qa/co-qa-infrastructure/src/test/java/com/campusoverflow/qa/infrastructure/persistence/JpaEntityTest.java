package com.campusoverflow.qa.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.Test;

/**
 * JPA 实体的构造与访问器契约：适配器依赖这些 getter/setter 搬运字段，
 * 默认值（计数器 0、tags 空集、id 未生成）也在这里固化。
 */
class JpaEntityTest {

    private static final Instant NOW = Instant.parse("2026-12-01T00:00:00Z");
    private static final Instant LATER = Instant.parse("2026-12-02T00:00:00Z");

    @Test
    void questionEntityDefaultsAndAccessors() {
        QuestionJpaEntity entity = new QuestionJpaEntity(7L, 3L, NOW);

        assertThat(entity.getId()).isNull();
        assertThat(entity.getAuthorId()).isEqualTo(7L);
        assertThat(entity.getCourseId()).isEqualTo(3L);
        assertThat(entity.getTags()).isEmpty();
        assertThat(entity.getScore()).isZero();
        assertThat(entity.getAnswerCount()).isZero();
        assertThat(entity.getViewCount()).isZero();
        assertThat(entity.getCreatedAt()).isEqualTo(NOW);
        assertThat(entity.getVersion()).isZero();

        entity.setTitle("标题");
        entity.setBody("正文");
        entity.getTags().add("java");
        entity.setAcceptedAnswerId(11L);
        entity.setUpdatedAt(LATER);
        entity.setDeletedAt(LATER);

        assertThat(entity.getTitle()).isEqualTo("标题");
        assertThat(entity.getBody()).isEqualTo("正文");
        assertThat(entity.getTags()).containsExactly("java");
        assertThat(entity.getAcceptedAnswerId()).isEqualTo(11L);
        assertThat(entity.getUpdatedAt()).isEqualTo(LATER);
        assertThat(entity.getDeletedAt()).isEqualTo(LATER);
    }

    @Test
    void answerEntityDefaultsAndAccessors() {
        AnswerJpaEntity entity = new AnswerJpaEntity(10L, 8L, NOW);

        assertThat(entity.getId()).isNull();
        assertThat(entity.getQuestionId()).isEqualTo(10L);
        assertThat(entity.getAuthorId()).isEqualTo(8L);
        assertThat(entity.getScore()).isZero();
        assertThat(entity.getEndorsedBy()).isNull();
        assertThat(entity.getCreatedAt()).isEqualTo(NOW);
        assertThat(entity.getVersion()).isZero();

        entity.setBody("回答");
        entity.setEndorsedBy(2L);
        entity.setUpdatedAt(LATER);
        entity.setDeletedAt(LATER);

        assertThat(entity.getBody()).isEqualTo("回答");
        assertThat(entity.getEndorsedBy()).isEqualTo(2L);
        assertThat(entity.getUpdatedAt()).isEqualTo(LATER);
        assertThat(entity.getDeletedAt()).isEqualTo(LATER);
    }

    @Test
    void commentEntityAccessors() {
        CommentJpaEntity entity = new CommentJpaEntity("ANSWER", 11L, 10L, 9L, 30L, "评论", NOW);

        assertThat(entity.getId()).isNull();
        assertThat(entity.getTargetType()).isEqualTo("ANSWER");
        assertThat(entity.getTargetId()).isEqualTo(11L);
        assertThat(entity.getQuestionId()).isEqualTo(10L);
        assertThat(entity.getAuthorId()).isEqualTo(9L);
        assertThat(entity.getParentId()).isEqualTo(30L);
        assertThat(entity.getBody()).isEqualTo("评论");
        assertThat(entity.getCreatedAt()).isEqualTo(NOW);
    }

    @Test
    void voteEntityDefaultsAndAccessors() {
        VoteJpaEntity entity = new VoteJpaEntity(9L, "QUESTION", 10L);

        assertThat(entity.getId()).isNull();
        assertThat(entity.getVoterId()).isEqualTo(9L);
        assertThat(entity.getTargetType()).isEqualTo("QUESTION");
        assertThat(entity.getTargetId()).isEqualTo(10L);
        assertThat(entity.getValue()).isZero();

        entity.setValue(1);
        entity.setUpdatedAt(LATER);

        assertThat(entity.getValue()).isEqualTo(1);
        assertThat(entity.getUpdatedAt()).isEqualTo(LATER);
    }

    @Test
    void protectedNoArgConstructorsExistForJpa() {
        // JPA 反射实例化依赖 protected 无参构造；同包测试可直接调用固化这一契约。
        assertThat(new QuestionJpaEntity()).isNotNull();
        assertThat(new AnswerJpaEntity()).isNotNull();
        assertThat(new CommentJpaEntity()).isNotNull();
        assertThat(new VoteJpaEntity()).isNotNull();
    }
}
