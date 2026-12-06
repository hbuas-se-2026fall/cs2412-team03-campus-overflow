package com.campusoverflow.qa.infrastructure.query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.campusoverflow.qa.application.query.AnswerRow;
import com.campusoverflow.qa.application.query.CommentRow;
import com.campusoverflow.qa.application.query.QuestionRow;
import com.campusoverflow.qa.application.query.TagView;
import com.campusoverflow.shared.page.PageRequest;
import com.campusoverflow.shared.page.PageResult;
import java.sql.ResultSet;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/**
 * 读模型 JDBC 实现的行映射契约测试：NamedParameterJdbcTemplate 全部 mock，
 * 用 Answer 驱动 RowMapper / RowCallbackHandler 回调，验证列映射、空值处理与标签拼装。
 */
@ExtendWith(MockitoExtension.class)
class JdbcQaReadModelTest {

    private static final LocalDateTime CREATED = LocalDateTime.of(2026, 12, 1, 8, 0);
    private static final LocalDateTime UPDATED = LocalDateTime.of(2026, 12, 2, 9, 30);

    @Mock private NamedParameterJdbcTemplate jdbc;

    private JdbcQaReadModel readModel() {
        return new JdbcQaReadModel(jdbc);
    }

    private ResultSet questionResultSet(long id, boolean nullables) throws Exception {
        ResultSet rs = mock(ResultSet.class);
        when(rs.getLong("id")).thenReturn(id);
        when(rs.getLong("author_id")).thenReturn(7L);
        when(rs.getLong("course_id")).thenReturn(nullables ? 0L : 3L);
        when(rs.getString("title")).thenReturn("标题" + id);
        when(rs.getString("body")).thenReturn("正文" + id);
        when(rs.getLong("accepted_answer_id")).thenReturn(nullables ? 0L : 11L);
        when(rs.wasNull()).thenReturn(nullables);
        when(rs.getInt("score")).thenReturn(5);
        when(rs.getInt("answer_count")).thenReturn(2);
        when(rs.getInt("view_count")).thenReturn(100);
        when(rs.getObject("created_at", LocalDateTime.class)).thenReturn(CREATED);
        when(rs.getObject("updated_at", LocalDateTime.class)).thenReturn(UPDATED);
        return rs;
    }

    @SuppressWarnings("unchecked")
    private <T> void stubRowMapperQuery(List<ResultSet> rows) {
        when(jdbc.query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class)))
                .thenAnswer(invocation -> {
                    RowMapper<T> mapper = invocation.getArgument(2);
                    java.util.List<T> mapped = new java.util.ArrayList<>();
                    for (int i = 0; i < rows.size(); i++) {
                        mapped.add(mapper.mapRow(rows.get(i), i));
                    }
                    return mapped;
                });
    }

    @Test
    void listQuestionsMapsRowsAttachesTagsAndCountsTotal() throws Exception {
        when(jdbc.queryForObject(anyString(), any(MapSqlParameterSource.class), eq(Long.class)))
                .thenReturn(2L);
        stubRowMapperQuery(List.of(questionResultSet(10L, false), questionResultSet(12L, true)));
        // 标签拼装走 RowCallbackHandler 重载
        when(jdbc.query(anyString(), any(MapSqlParameterSource.class), any(RowCallbackHandler.class)))
                .thenAnswer(invocation -> {
                    RowCallbackHandler handler = invocation.getArgument(2);
                    ResultSet tagRs = mock(ResultSet.class);
                    when(tagRs.getLong("question_id")).thenReturn(10L, 10L);
                    when(tagRs.getString("tag")).thenReturn("java", "redis");
                    handler.processRow(tagRs);
                    handler.processRow(tagRs);
                    return null;
                });

        PageResult<QuestionRow> result = readModel().listQuestions(3L, new PageRequest(1, 20));

        assertThat(result.total()).isEqualTo(2L);
        assertThat(result.items()).hasSize(2);
        QuestionRow first = result.items().get(0);
        assertThat(first.courseId()).isEqualTo(3L);
        assertThat(first.acceptedAnswerId()).isEqualTo(11L);
        assertThat(first.tags()).containsExactly("java", "redis");
        assertThat(first.createdAt()).isEqualTo(Instant.parse("2026-12-01T08:00:00Z"));
        assertThat(first.updatedAt()).isEqualTo(Instant.parse("2026-12-02T09:30:00Z"));
        QuestionRow second = result.items().get(1);
        assertThat(second.courseId()).isNull();
        assertThat(second.acceptedAnswerId()).isNull();
        assertThat(second.tags()).isEmpty();
    }

    @Test
    void listQuestionsWithoutCourseAndNullTotal() throws Exception {
        when(jdbc.queryForObject(anyString(), any(MapSqlParameterSource.class), eq(Long.class)))
                .thenReturn(null);
        stubRowMapperQuery(List.of());

        PageResult<QuestionRow> result = readModel().listQuestions(null, new PageRequest(1, 10));

        assertThat(result.total()).isZero();
        assertThat(result.items()).isEmpty();
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).queryForObject(sql.capture(), any(MapSqlParameterSource.class), eq(Long.class));
        assertThat(sql.getValue()).doesNotContain("course_id = :courseId");
    }

    @Test
    void findQuestionReturnsMappedRowWithTags() throws Exception {
        stubRowMapperQuery(List.of(questionResultSet(10L, false)));
        when(jdbc.query(anyString(), any(MapSqlParameterSource.class), any(RowCallbackHandler.class)))
                .thenAnswer(invocation -> {
                    RowCallbackHandler handler = invocation.getArgument(2);
                    ResultSet tagRs = mock(ResultSet.class);
                    when(tagRs.getLong("question_id")).thenReturn(10L);
                    when(tagRs.getString("tag")).thenReturn("java");
                    handler.processRow(tagRs);
                    return null;
                });

        QuestionRow row = readModel().findQuestion(10L).orElseThrow();

        assertThat(row.title()).isEqualTo("标题10");
        assertThat(row.tags()).containsExactly("java");
        assertThat(row.score()).isEqualTo(5);
    }

    @Test
    void findQuestionEmptyWhenMissing() throws Exception {
        stubRowMapperQuery(List.of());

        assertThat(readModel().findQuestion(99L)).isEmpty();
    }

    @Test
    void findAnswersMapsNullableEndorsedBy() throws Exception {
        ResultSet rs = mock(ResultSet.class);
        when(rs.getLong("id")).thenReturn(11L);
        when(rs.getLong("author_id")).thenReturn(8L);
        when(rs.getString("body")).thenReturn("回答正文");
        when(rs.getInt("score")).thenReturn(15);
        when(rs.getLong("endorsed_by")).thenReturn(0L);
        when(rs.wasNull()).thenReturn(true);
        when(rs.getObject("created_at", LocalDateTime.class)).thenReturn(CREATED);
        when(rs.getObject("updated_at", LocalDateTime.class)).thenReturn(UPDATED);
        stubRowMapperQuery(List.of(rs));

        List<AnswerRow> rows = readModel().findAnswers(10L);

        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).endorsedBy()).isNull();
        assertThat(rows.get(0).score()).isEqualTo(15);
    }

    @Test
    void findCommentsMapsNullableParentId() throws Exception {
        ResultSet rs = mock(ResultSet.class);
        when(rs.getLong("id")).thenReturn(31L);
        when(rs.getString("target_type")).thenReturn("QUESTION");
        when(rs.getLong("target_id")).thenReturn(10L);
        when(rs.getLong("author_id")).thenReturn(9L);
        when(rs.getLong("parent_id")).thenReturn(30L);
        when(rs.wasNull()).thenReturn(false);
        when(rs.getString("body")).thenReturn("评论内容");
        when(rs.getObject("created_at", LocalDateTime.class)).thenReturn(CREATED);
        stubRowMapperQuery(List.of(rs));

        List<CommentRow> rows = readModel().findComments(10L);

        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).parentId()).isEqualTo(30L);
        assertThat(rows.get(0).targetType()).isEqualTo("QUESTION");
    }

    @Test
    void findMyVotesWithAnswersBuildsKeyMap() throws Exception {
        when(jdbc.query(anyString(), any(MapSqlParameterSource.class), any(RowCallbackHandler.class)))
                .thenAnswer(invocation -> {
                    String sql = invocation.getArgument(0);
                    assertThat(sql).contains("target_id IN (:aids)");
                    RowCallbackHandler handler = invocation.getArgument(2);
                    ResultSet rs = mock(ResultSet.class);
                    when(rs.getString("target_type")).thenReturn("QUESTION", "ANSWER");
                    when(rs.getLong("target_id")).thenReturn(10L, 11L);
                    when(rs.getInt("value")).thenReturn(1, -1);
                    handler.processRow(rs);
                    handler.processRow(rs);
                    return null;
                });

        Map<String, Integer> votes = readModel().findMyVotes(9L, 10L, List.of(11L, 12L));

        assertThat(votes).containsEntry("QUESTION:10", 1).containsEntry("ANSWER:11", -1);
    }

    @Test
    void findMyVotesWithoutAnswersOnlyQueriesQuestion() throws Exception {
        when(jdbc.query(anyString(), any(MapSqlParameterSource.class), any(RowCallbackHandler.class)))
                .thenAnswer(invocation -> {
                    String sql = invocation.getArgument(0);
                    assertThat(sql).doesNotContain("IN (:aids)");
                    return null;
                });

        assertThat(readModel().findMyVotes(9L, 10L, List.of())).isEmpty();
    }

    @Test
    void popularTagsMapsRows() throws Exception {
        ResultSet rs = mock(ResultSet.class);
        when(rs.getString("name")).thenReturn("java");
        when(rs.getLong("question_count")).thenReturn(42L);
        stubRowMapperQuery(List.of(rs));

        List<TagView> tags = readModel().popularTags(10);

        assertThat(tags).containsExactly(new TagView("java", 42L));
    }
}
