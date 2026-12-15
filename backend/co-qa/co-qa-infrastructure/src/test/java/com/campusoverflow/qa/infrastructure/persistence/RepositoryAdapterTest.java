package com.campusoverflow.qa.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.campusoverflow.qa.domain.Answer;
import com.campusoverflow.qa.domain.Comment;
import com.campusoverflow.qa.domain.MarkdownBody;
import com.campusoverflow.qa.domain.Question;
import com.campusoverflow.qa.domain.Tags;
import com.campusoverflow.qa.domain.TargetType;
import com.campusoverflow.qa.domain.Title;
import com.campusoverflow.qa.domain.Vote;
import java.lang.reflect.Field;
import java.time.Instant;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * 四个仓储适配器的映射契约测试：JPA 仓储全部 mock，只验证领域对象与实体之间的
 * 字段搬运、ID 回填与计数器委托，不需要数据库。
 */
@ExtendWith(MockitoExtension.class)
class RepositoryAdapterTest {

    private static final Instant NOW = Instant.parse("2026-12-01T00:00:00Z");
    private static final Instant LATER = Instant.parse("2026-12-02T00:00:00Z");

    @Mock private QuestionJpaRepository questionJpa;
    @Mock private AnswerJpaRepository answerJpa;
    @Mock private CommentJpaRepository commentJpa;
    @Mock private VoteJpaRepository voteJpa;

    private static void setField(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    // ---------- Question ----------

    @Test
    void questionFindByIdMapsEntityToDomain() throws Exception {
        QuestionJpaEntity entity = new QuestionJpaEntity(7L, 3L, NOW);
        setField(entity, "id", 10L);
        entity.setTitle("如何理解跳表的时间复杂度分析");
        entity.setBody("正文内容足够长，正文内容足够长。");
        entity.getTags().addAll(List.of("java", "redis"));
        entity.setAcceptedAnswerId(11L);
        setField(entity, "score", 5);
        setField(entity, "answerCount", 2);
        setField(entity, "viewCount", 100);
        entity.setUpdatedAt(LATER);
        setField(entity, "version", 4L);
        when(questionJpa.findById(10L)).thenReturn(Optional.of(entity));

        Question question = new QuestionRepositoryAdapter(questionJpa).findById(10L).orElseThrow();

        assertThat(question.id()).isEqualTo(10L);
        assertThat(question.authorId()).isEqualTo(7L);
        assertThat(question.courseId()).isEqualTo(3L);
        assertThat(question.title().value()).isEqualTo("如何理解跳表的时间复杂度分析");
        assertThat(question.tags().names()).containsExactlyInAnyOrder("java", "redis");
        assertThat(question.acceptedAnswerId()).isEqualTo(11L);
        assertThat(question.score()).isEqualTo(5);
        assertThat(question.answerCount()).isEqualTo(2);
        assertThat(question.viewCount()).isEqualTo(100);
        assertThat(question.createdAt()).isEqualTo(NOW);
        assertThat(question.updatedAt()).isEqualTo(LATER);
        assertThat(question.version()).isEqualTo(4L);
    }

    @Test
    void questionFindByIdEmptyWhenMissing() {
        when(questionJpa.findById(99L)).thenReturn(Optional.empty());

        assertThat(new QuestionRepositoryAdapter(questionJpa).findById(99L)).isEmpty();
    }

    @Test
    void questionSaveNewAssignsGeneratedIdAndCopiesFields() throws Exception {
        Question question = Question.post(7L, 3L, new Title("如何理解跳表的时间复杂度分析"),
                new MarkdownBody("正文内容足够长，正文内容足够长。"), Tags.of(List.of("Java", "#Redis")), NOW);
        QuestionJpaEntity saved = new QuestionJpaEntity(7L, 3L, NOW);
        setField(saved, "id", 42L);
        when(questionJpa.save(any())).thenReturn(saved);

        Question result = new QuestionRepositoryAdapter(questionJpa).save(question);

        assertThat(result.id()).isEqualTo(42L);
        ArgumentCaptor<QuestionJpaEntity> captor = ArgumentCaptor.forClass(QuestionJpaEntity.class);
        verify(questionJpa).save(captor.capture());
        assertThat(captor.getValue().getTitle()).isEqualTo("如何理解跳表的时间复杂度分析");
        assertThat(captor.getValue().getTags()).containsExactlyInAnyOrder("java", "redis");
        assertThat(captor.getValue().getUpdatedAt()).isEqualTo(NOW);
    }

    @Test
    void questionSaveExistingUpdatesEntityWithoutTouchingCounters() throws Exception {
        Question question = Question.reconstitute(10L, 7L, 3L, new Title("如何理解跳表的时间复杂度分析"),
                new MarkdownBody("正文内容足够长，正文内容足够长。"), Tags.of(List.of("java")),
                11L, 5, 2, 100, NOW, LATER, null, 4L);
        QuestionJpaEntity entity = new QuestionJpaEntity(7L, 3L, NOW);
        setField(entity, "id", 10L);
        setField(entity, "score", 9);
        entity.getTags().add("old-tag");
        when(questionJpa.findById(10L)).thenReturn(Optional.of(entity));
        when(questionJpa.save(entity)).thenReturn(entity);

        new QuestionRepositoryAdapter(questionJpa).save(question);

        // 计数器只由原子 UPDATE 维护，save 不回写，防止覆盖并发增量。
        assertThat(entity.getScore()).isEqualTo(9);
        assertThat(entity.getTags()).containsExactly("java");
        assertThat(entity.getAcceptedAnswerId()).isEqualTo(11L);
        assertThat(entity.getUpdatedAt()).isEqualTo(LATER);
    }

    @Test
    void questionSaveExistingMissingEntityThrows() {
        Question question = Question.reconstitute(10L, 7L, null, new Title("如何理解跳表的时间复杂度分析"),
                new MarkdownBody("正文内容足够长，正文内容足够长。"), Tags.of(List.of("java")),
                null, 0, 0, 0, NOW, NOW, null, 0L);
        when(questionJpa.findById(10L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> new QuestionRepositoryAdapter(questionJpa).save(question))
                .isInstanceOf(NoSuchElementException.class);
    }

    @Test
    void questionAdjustCountersDelegateToJpa() {
        QuestionRepositoryAdapter adapter = new QuestionRepositoryAdapter(questionJpa);

        adapter.adjustAnswerCount(10L, 1);
        adapter.adjustScore(10L, -2);

        verify(questionJpa).adjustAnswerCount(10L, 1);
        verify(questionJpa).adjustScore(10L, -2);
    }

    // ---------- Answer ----------

    @Test
    void answerFindByIdMapsEntityToDomain() throws Exception {
        AnswerJpaEntity entity = new AnswerJpaEntity(10L, 8L, NOW);
        setField(entity, "id", 11L);
        entity.setBody("回答正文足够长。");
        setField(entity, "score", 15);
        entity.setEndorsedBy(2L);
        entity.setUpdatedAt(LATER);
        when(answerJpa.findById(11L)).thenReturn(Optional.of(entity));

        Answer answer = new AnswerRepositoryAdapter(answerJpa).findById(11L).orElseThrow();

        assertThat(answer.questionId()).isEqualTo(10L);
        assertThat(answer.authorId()).isEqualTo(8L);
        assertThat(answer.body().value()).isEqualTo("回答正文足够长。");
        assertThat(answer.score()).isEqualTo(15);
        assertThat(answer.endorsedBy()).isEqualTo(2L);
        assertThat(answer.updatedAt()).isEqualTo(LATER);
    }

    @Test
    void answerSaveNewAssignsIdAndExistingUpdates() throws Exception {
        Answer fresh = Answer.reconstitute(null, 10L, 8L, new MarkdownBody("回答正文足够长。"),
                0, null, NOW, NOW, null, 0L);
        AnswerJpaEntity saved = new AnswerJpaEntity(10L, 8L, NOW);
        setField(saved, "id", 21L);
        when(answerJpa.save(any())).thenReturn(saved);

        assertThat(new AnswerRepositoryAdapter(answerJpa).save(fresh).id()).isEqualTo(21L);

        Answer existing = Answer.reconstitute(21L, 10L, 8L, new MarkdownBody("改后的回答正文。"),
                3, 2L, NOW, LATER, null, 1L);
        AnswerJpaEntity entity = new AnswerJpaEntity(10L, 8L, NOW);
        setField(entity, "id", 21L);
        when(answerJpa.findById(21L)).thenReturn(Optional.of(entity));
        when(answerJpa.save(entity)).thenReturn(entity);

        new AnswerRepositoryAdapter(answerJpa).save(existing);

        assertThat(entity.getBody()).isEqualTo("改后的回答正文。");
        assertThat(entity.getEndorsedBy()).isEqualTo(2L);
        assertThat(entity.getUpdatedAt()).isEqualTo(LATER);
    }

    @Test
    void answerAdjustScoreDelegates() {
        new AnswerRepositoryAdapter(answerJpa).adjustScore(11L, 1);

        verify(answerJpa).adjustScore(11L, 1);
    }

    // ---------- Comment ----------

    @Test
    void commentFindByIdMapsEntityToDomain() throws Exception {
        CommentJpaEntity entity = new CommentJpaEntity("ANSWER", 11L, 10L, 9L, null, "评论内容", NOW);
        setField(entity, "id", 31L);
        when(commentJpa.findById(31L)).thenReturn(Optional.of(entity));

        Comment comment = new CommentRepositoryAdapter(commentJpa).findById(31L).orElseThrow();

        assertThat(comment.targetType()).isEqualTo(TargetType.ANSWER);
        assertThat(comment.targetId()).isEqualTo(11L);
        assertThat(comment.questionId()).isEqualTo(10L);
        assertThat(comment.body()).isEqualTo("评论内容");
    }

    @Test
    void commentSaveNewAssignsId() throws Exception {
        Comment comment = Comment.post(TargetType.QUESTION, 10L, 10L, 9L, null, "评论内容", NOW);
        CommentJpaEntity saved = new CommentJpaEntity("QUESTION", 10L, 10L, 9L, null, "评论内容", NOW);
        setField(saved, "id", 31L);
        when(commentJpa.save(any())).thenReturn(saved);

        assertThat(new CommentRepositoryAdapter(commentJpa).save(comment).id()).isEqualTo(31L);
        ArgumentCaptor<CommentJpaEntity> captor = ArgumentCaptor.forClass(CommentJpaEntity.class);
        verify(commentJpa).save(captor.capture());
        assertThat(captor.getValue().getTargetType()).isEqualTo("QUESTION");
        assertThat(captor.getValue().getCreatedAt()).isEqualTo(NOW);
    }

    @Test
    void commentSaveExistingIsNoOpBecauseCommentsAreImmutable() {
        Comment comment = Comment.reconstitute(31L, TargetType.QUESTION, 10L, 10L, 9L, null, "评论内容", NOW);

        assertThat(new CommentRepositoryAdapter(commentJpa).save(comment)).isSameAs(comment);
        verifyNoInteractions(commentJpa);
    }

    // ---------- Vote ----------

    @Test
    void voteFindMapsEntityToDomain() throws Exception {
        VoteJpaEntity entity = new VoteJpaEntity(9L, "ANSWER", 11L);
        setField(entity, "id", 41L);
        entity.setValue(-1);
        entity.setUpdatedAt(LATER);
        when(voteJpa.findByVoterIdAndTargetTypeAndTargetId(9L, "ANSWER", 11L))
                .thenReturn(Optional.of(entity));

        Vote vote = new VoteRepositoryAdapter(voteJpa).find(9L, TargetType.ANSWER, 11L).orElseThrow();

        assertThat(vote.id()).isEqualTo(41L);
        assertThat(vote.value()).isEqualTo(-1);
        assertThat(vote.updatedAt()).isEqualTo(LATER);
    }

    @Test
    void voteSaveNewAndExisting() throws Exception {
        Vote fresh = Vote.cast(9L, 8L, TargetType.ANSWER, 11L, 1, NOW);
        VoteJpaEntity saved = new VoteJpaEntity(9L, "ANSWER", 11L);
        setField(saved, "id", 41L);
        when(voteJpa.save(any())).thenReturn(saved);

        assertThat(new VoteRepositoryAdapter(voteJpa).save(fresh).id()).isEqualTo(41L);

        Vote existing = Vote.reconstitute(41L, 9L, TargetType.ANSWER, 11L, -1, LATER);
        VoteJpaEntity entity = new VoteJpaEntity(9L, "ANSWER", 11L);
        setField(entity, "id", 41L);
        when(voteJpa.findById(41L)).thenReturn(Optional.of(entity));
        when(voteJpa.save(entity)).thenReturn(entity);

        new VoteRepositoryAdapter(voteJpa).save(existing);

        assertThat(entity.getValue()).isEqualTo(-1);
        assertThat(entity.getUpdatedAt()).isEqualTo(LATER);
    }

    @Test
    void voteDeleteOnlyWhenPersisted() {
        VoteRepositoryAdapter adapter = new VoteRepositoryAdapter(voteJpa);
        Vote transientVote = Vote.cast(9L, 8L, TargetType.ANSWER, 11L, 1, NOW);
        Vote persisted = Vote.reconstitute(41L, 9L, TargetType.ANSWER, 11L, 1, NOW);

        adapter.delete(transientVote);
        verify(voteJpa, never()).deleteById(any());

        adapter.delete(persisted);
        verify(voteJpa).deleteById(41L);
    }
}
