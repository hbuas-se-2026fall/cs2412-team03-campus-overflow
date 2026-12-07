package com.campusoverflow.discovery.infrastructure.search;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.campusoverflow.discovery.domain.search.SearchDocument;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/**
 * 搜索投影写端：参数绑定、幂等插入、标签整体替换、候选查询的空集合防护。
 *
 * <p>这一层全靠 SQL 正确性，测试的价值在于「绑了什么参数、发了几条语句」，
 * 尤其是标签先删后插的顺序和空列表时不发 INSERT。
 */
class JdbcSearchIndexTest {

    private static final Instant NOW = Instant.parse("2026-11-10T08:00:00Z");

    private NamedParameterJdbcTemplate jdbc;
    private JdbcSearchIndex index;

    @BeforeEach
    void setUp() {
        jdbc = mock(NamedParameterJdbcTemplate.class);
        index = new JdbcSearchIndex(jdbc);
    }

    private static SearchDocument doc() {
        return new SearchDocument(7L, 3L, 42L, "如何配置 Redis 缓存", "正文内容", List.of("redis", "缓存"), NOW);
    }

    // ---------------- 写入 ----------------

    @Test
    void insertBindsAllDocumentFields() {
        when(jdbc.update(anyString(), any(MapSqlParameterSource.class))).thenReturn(1);

        index.insert(doc());

        ArgumentCaptor<MapSqlParameterSource> captor = ArgumentCaptor.forClass(MapSqlParameterSource.class);
        verify(jdbc, times(2)).update(anyString(), captor.capture()); // 1 次 doc + 1 次 delete tags
        var p = captor.getAllValues().get(0);
        assertThat(p.getValue("id")).isEqualTo(7L);
        assertThat(p.getValue("courseId")).isEqualTo(3L);
        assertThat(p.getValue("authorId")).isEqualTo(42L);
        assertThat(p.getValue("title")).isEqualTo("如何配置 Redis 缓存");
        assertThat(p.getValue("tagCount")).isEqualTo(2);
    }

    @Test
    void insertAlsoWritesTags() {
        when(jdbc.update(anyString(), any(MapSqlParameterSource.class))).thenReturn(1);

        index.insert(doc());

        // 有标签时必须发一次 batchUpdate 写 dis_question_tag
        verify(jdbc).batchUpdate(anyString(), any(MapSqlParameterSource[].class));
    }

    /** 标签是整体替换：必须先删后插，否则旧标签会残留导致相关度算错。 */
    @Test
    void insertDeletesOldTagsBeforeInsertingNewOnes() {
        when(jdbc.update(anyString(), any(MapSqlParameterSource.class))).thenReturn(1);

        index.insert(doc());

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc, times(2)).update(sql.capture(), any(MapSqlParameterSource.class));
        assertThat(sql.getAllValues().get(1)).contains("DELETE FROM dis_question_tag");
    }

    /** 标签为空时不能发空数组的 batchUpdate。 */
    @Test
    void insertWithNoTagsSkipsBatchInsert() {
        when(jdbc.update(anyString(), any(MapSqlParameterSource.class))).thenReturn(1);
        SearchDocument noTags = new SearchDocument(7L, null, 42L, "无标签问题内容", "正文", List.of(), NOW);

        index.insert(noTags);

        verify(jdbc, never()).batchUpdate(anyString(), any(MapSqlParameterSource[].class));
    }

    @Test
    void updateTextBindsNewTextAndTags() {
        when(jdbc.update(anyString(), any(MapSqlParameterSource.class))).thenReturn(1);

        index.updateText(7L, "改后标题内容", "改后正文", List.of("java"), NOW);

        ArgumentCaptor<MapSqlParameterSource> captor = ArgumentCaptor.forClass(MapSqlParameterSource.class);
        verify(jdbc, times(2)).update(anyString(), captor.capture());
        var p = captor.getAllValues().get(0);
        assertThat(p.getValue("id")).isEqualTo(7L);
        assertThat(p.getValue("title")).isEqualTo("改后标题内容");
        assertThat(p.getValue("tagCount")).isEqualTo(1);
    }

    // ---------------- 计数/分数调整 ----------------

    @Test
    void adjustAnswerCountAndScoreBindDelta() {
        index.adjustAnswerCount(7L, -1, NOW);
        index.adjustScore(7L, 5);

        ArgumentCaptor<MapSqlParameterSource> captor = ArgumentCaptor.forClass(MapSqlParameterSource.class);
        verify(jdbc, times(2)).update(anyString(), captor.capture());
        assertThat(captor.getAllValues().get(0).getValue("delta")).isEqualTo(-1);
        assertThat(captor.getAllValues().get(1).getValue("delta")).isEqualTo(5);
    }

    @Test
    void markAcceptedSetsFlagAndActivity() {
        index.markAccepted(7L, NOW);

        ArgumentCaptor<MapSqlParameterSource> captor = ArgumentCaptor.forClass(MapSqlParameterSource.class);
        verify(jdbc).update(anyString(), captor.capture());
        assertThat(captor.getValue().getValue("id")).isEqualTo(7L);
    }

    @Test
    void setBountyOpenAndMarkDeleted() {
        index.setBountyOpen(7L, true);
        index.markDeleted(7L);

        ArgumentCaptor<MapSqlParameterSource> captor = ArgumentCaptor.forClass(MapSqlParameterSource.class);
        verify(jdbc, times(2)).update(anyString(), captor.capture());
        assertThat(captor.getAllValues().get(0).getValue("open")).isEqualTo(true);
        assertThat(captor.getAllValues().get(1).getValue("id")).isEqualTo(7L);
    }

    @Test
    void findTagsQueriesByQuestionId() {
        when(jdbc.queryForList(anyString(), any(MapSqlParameterSource.class), eq(String.class)))
                .thenReturn(List.of("redis", "缓存"));

        assertThat(index.findTags(7L)).containsExactly("redis", "缓存");
    }
}
