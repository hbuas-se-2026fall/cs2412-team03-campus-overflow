package com.campusoverflow.qa.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.campusoverflow.qa.domain.Answer;
import com.campusoverflow.qa.domain.Comment;
import com.campusoverflow.qa.domain.MarkdownBody;
import com.campusoverflow.qa.domain.Question;
import com.campusoverflow.qa.domain.Tags;
import com.campusoverflow.qa.domain.TargetType;
import com.campusoverflow.qa.domain.Title;
import com.campusoverflow.shared.security.Actor;
import com.campusoverflow.shared.security.Role;
import java.time.Instant;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** 三个 JPA 适配器的读写映射、计数器原子更新与「不回写计数器」约束。 */
class QuestionAnswerCommentAdapterTest {

    private final QuestionJpaRepository questionJpa = mock(QuestionJpaRepository.class);
    private final QuestionRepositoryAdapter questions = new QuestionRepositoryAdapter(questionJpa);
    private final AnswerJpaRepository answerJpa = mock(AnswerJpaRepository.class);
    private final AnswerRepositoryAdapter answers = new AnswerRepositoryAdapter(answerJpa);
    private final CommentJpaRepository commentJpa = mock(CommentJpaRepository.class);
    private final CommentRepositoryAdapter comments = new CommentRepositoryAdapter(commentJpa);
    private final Instant createdAt = Instant.parse("2026-12-01T00:00:00Z");
    private final Instant updatedAt = Instant.parse("2026-12-01T01:00:00Z");

    // ---------- Question ----------

    @Test
    void questionRoundTripKeepsAttributes() {
        QuestionJpaEntity e = new QuestionJpaEntity(7L, 10L, createdAt);
        setField(e, "id", 1L);
        e.setTitle("如何配置 Redis");
        e.setBody("正文");
        e.getTags().addAll(List.of("redis", "配置"));
        e.setAcceptedAnswerId(5L);
        e.setUpdatedAt(updatedAt);
        when(questionJpa.findById(1L)).thenReturn(Optional.of(e));

        Question q = questions.findById(1L).orElseThrow();

        assertThat(q.id()).isEqualTo(1L);
        assertThat(q.authorId()).isEqualTo(7L);
        assertThat(q.courseId()).isEqualTo(10L);
        assertThat(q.title().value()).isEqualTo("如何配置 Redis");
        assertThat(q.body().value()).isEqualTo("正文");
        assertThat(q.tags().names()).containsExactlyInAnyOrder("redis", "配置");
        assertThat(q.acceptedAnswerId()).isEqualTo(5L);
        assertThat(q.updatedAt()).isEqualTo(updatedAt);
    }

    @Test
    void questionFindMissingReturnsEmpty() {
        when(questionJpa.findById(9L)).thenReturn(Optional.empty());
        assertThat(questions.findById(9L)).isEmpty();
    }

    @Test
    void questionSaveOnNewAggregateAssignsGeneratedIdAndReplacesTags() {
        Question q = Question.post(7L, 10L, new Title("如何正确配置 Redis 缓存"), new MarkdownBody("正文"),
                Tags.of(List.of("a", "b")), createdAt);        when(questionJpa.save(any(QuestionJpaEntity.class))).thenAnswer(inv -> {
            QuestionJpaEntity entity = inv.getArgument(0);
            setField(entity, "id", 42L);
            return entity;
        });

        questions.save(q);

        ArgumentCaptor<QuestionJpaEntity> captor = ArgumentCaptor.forClass(QuestionJpaEntity.class);
        verify(questionJpa).save(captor.capture());
        QuestionJpaEntity persisted = captor.getValue();
        assertThat(persisted.getAuthorId()).isEqualTo(7L);
        assertThat(persisted.getCourseId()).isEqualTo(10L);
        assertThat(persisted.getTitle()).isEqualTo("如何正确配置 Redis 缓存");
        assertThat(persisted.getBody()).isEqualTo("正文");
        assertThat(persisted.getTags()).containsExactlyInAnyOrder("a", "b");
        assertThat(q.id()).isEqualTo(42L);
    }

    @Test
    void questionUpdateDoesNotWriteBackCounters() {
        // 计数器只允许由原子 UPDATE 维护，读-改-写会覆盖并发增量
        QuestionJpaEntity existing = new QuestionJpaEntity(7L, 10L, createdAt);
        setField(existing, "id", 1L);
        setField(existing, "score", 15);
        setField(existing, "answerCount", 4);
        setField(existing, "viewCount", 99);
        when(questionJpa.findById(1L)).thenReturn(Optional.of(existing));
        when(questionJpa.save(existing)).thenReturn(existing);

        Question q = Question.reconstitute(1L, 7L, 10L, new Title("对于缓存策略的一点疑问"), new MarkdownBody("新正文"),
                Tags.of(List.of("x")), null, 15, 4, 99, createdAt, updatedAt, null, 0L);
        q.edit(new Actor(7L, "小明", Role.STUDENT), false, new Title("关于缓存策略的最终结论"),
                new MarkdownBody("改后正文"), Tags.of(List.of("y")), updatedAt);

        questions.save(q);

        assertThat(existing.getTitle()).isEqualTo("关于缓存策略的最终结论");
        assertThat(existing.getTags()).containsExactly("y");
        assertThat(existing.getScore()).isEqualTo(15);
        assertThat(existing.getAnswerCount()).isEqualTo(4);
        assertThat(existing.getViewCount()).isEqualTo(99);
    }

    @Test
    void questionSaveOnMissingRowFailsLoudly() {
        when(questionJpa.findById(1L)).thenReturn(Optional.empty());
        Question q = Question.reconstitute(1L, 7L, 10L, new Title("如何正确配置 Redis 缓存"), new MarkdownBody("正文"),
                Tags.of(List.of("t")), null, 0, 0, 0, createdAt, updatedAt, null, 0L);

        assertThatThrownBy(() -> questions.save(q)).isInstanceOf(NoSuchElementException.class);
        verify(questionJpa, never()).save(any());
    }

    @Test
    void questionCounterUpdatesDelegateToAtomicSql() {
        questions.adjustAnswerCount(1L, 1);
        questions.adjustScore(1L, -2);
        verify(questionJpa).adjustAnswerCount(1L, 1);
        verify(questionJpa).adjustScore(1L, -2);
    }

    // ---------- Answer ----------

    @Test
    void answerRoundTripKeepsAttributes() {
        AnswerJpaEntity e = new AnswerJpaEntity(1L, 7L, createdAt);
        setField(e, "id", 5L);
        e.setBody("回答正文");
        e.setEndorsedBy(99L);
        e.setUpdatedAt(updatedAt);
        when(answerJpa.findById(5L)).thenReturn(Optional.of(e));

        Answer a = answers.findById(5L).orElseThrow();

        assertThat(a.id()).isEqualTo(5L);
        assertThat(a.questionId()).isEqualTo(1L);
        assertThat(a.authorId()).isEqualTo(7L);
        assertThat(a.body().value()).isEqualTo("回答正文");
        assertThat(a.endorsedBy()).isEqualTo(99L);
    }

    @Test
    void answerSaveOnNewAssignsId() {
        Question q = Question.post(7L, 10L, new Title("如何正确配置 Redis 缓存"), new MarkdownBody("正文"),
                Tags.of(List.of("a")), createdAt);
        q.assignId(1L);
        Answer a = Answer.submit(q, 9L, new MarkdownBody("正文"), createdAt);
        when(answerJpa.save(any(AnswerJpaEntity.class))).thenAnswer(inv -> {
            AnswerJpaEntity entity = inv.getArgument(0);
            setField(entity, "id", 8L);
            return entity;
        });

        answers.save(a);

        ArgumentCaptor<AnswerJpaEntity> captor = ArgumentCaptor.forClass(AnswerJpaEntity.class);
        verify(answerJpa).save(captor.capture());
        assertThat(captor.getValue().getQuestionId()).isEqualTo(1L);
        assertThat(captor.getValue().getAuthorId()).isEqualTo(9L);
        assertThat(captor.getValue().getBody()).isEqualTo("正文");
        assertThat(a.id()).isEqualTo(8L);
    }

    @Test
    void answerSaveOnExistingWritesEndorsementAndDeletion() {
        AnswerJpaEntity existing = new AnswerJpaEntity(1L, 7L, createdAt);
        setField(existing, "id", 5L);
        when(answerJpa.findById(5L)).thenReturn(Optional.of(existing));
        when(answerJpa.save(existing)).thenReturn(existing);

        Answer a = Answer.reconstitute(5L, 1L, 7L, new MarkdownBody("b"), 0, 99L, createdAt, updatedAt, null, 0L);
        answers.save(a);

        assertThat(existing.getEndorsedBy()).isEqualTo(99L);
        assertThat(existing.getUpdatedAt()).isEqualTo(updatedAt);
        verify(answerJpa).save(existing);
    }

    @Test
    void answerAdjustScoreDelegatesToAtomicSql() {
        answers.adjustScore(5L, 3);
        verify(answerJpa).adjustScore(5L, 3);
    }

    // ---------- Comment ----------

    @Test
    void commentSaveOnExistingIsNoOpBecauseCommentsAreImmutable() {
        Comment existing = Comment.reconstitute(3L, TargetType.ANSWER, 5L, 1L, 7L, null, "内容", createdAt);

        Comment saved = comments.save(existing);

        assertThat(saved).isSameAs(existing);
        verify(commentJpa, never()).save(any());
    }

    @Test
    void commentSaveOnNewInsertsAndAssignsId() {
        Comment c = Comment.post(TargetType.QUESTION, 1L, 1L, 7L, null, "评论", createdAt);
        when(commentJpa.save(any(CommentJpaEntity.class))).thenAnswer(inv -> {
            CommentJpaEntity entity = inv.getArgument(0);
            setField(entity, "id", 11L);
            return entity;
        });

        comments.save(c);

        ArgumentCaptor<CommentJpaEntity> captor = ArgumentCaptor.forClass(CommentJpaEntity.class);
        verify(commentJpa).save(captor.capture());
        assertThat(captor.getValue().getTargetType()).isEqualTo("QUESTION");
        assertThat(captor.getValue().getTargetId()).isEqualTo(1L);
        assertThat(captor.getValue().getBody()).isEqualTo("评论");
        assertThat(c.id()).isEqualTo(11L);
    }
    @Test
    void commentFindMapsTargetTypeAndParent() {
        CommentJpaEntity e = new CommentJpaEntity("ANSWER", 5L, 1L, 7L, 2L, "回复", createdAt);
        setField(e, "id", 3L);
        when(commentJpa.findById(3L)).thenReturn(Optional.of(e));

        Comment c = comments.findById(3L).orElseThrow();

        assertThat(c.id()).isEqualTo(3L);
        assertThat(c.targetType()).isEqualTo(TargetType.ANSWER);
        assertThat(c.targetId()).isEqualTo(5L);
        assertThat(c.questionId()).isEqualTo(1L);
        assertThat(c.authorId()).isEqualTo(7L);
        assertThat(c.parentId()).isEqualTo(2L);
        assertThat(c.body()).isEqualTo("回复");
    }

    @Test
    void commentFindMissingReturnsEmpty() {
        when(commentJpa.findById(4L)).thenReturn(Optional.empty());
        assertThat(comments.findById(4L)).isEmpty();
    }

    private static void setField(Object target, String name, Object value) {
        try {
            java.lang.reflect.Field field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            field.set(target, value);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
