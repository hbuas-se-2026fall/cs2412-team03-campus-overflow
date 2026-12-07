package com.campusoverflow.discovery.infrastructure.search;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.campusoverflow.discovery.domain.search.SearchHit;
import com.campusoverflow.discovery.domain.search.SearchQuery;
import com.campusoverflow.discovery.domain.search.SearchSort;
import com.campusoverflow.shared.page.PageRequest;
import com.campusoverflow.shared.page.PageResult;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/**
 * 搜索适配器模板：过滤条件拼装、排序选择、分页参数、标签回填。
 *
 * <p>用一个最小的测试子类把抽象方法填上，直接验「模板到底拼出了什么 SQL、
 * 绑了什么参数」。这里最值得盯的是：
 * <ul>
 *   <li>空结果时不能发 {@code IN ()}（那是 SQL 语法错误）；</li>
 *   <li>分页 offset 要按 page-1 算，差一位就是翻页重复或丢数据；</li>
 *   <li>排序字段只能来自枚举，不能拼用户输入。</li>
 * </ul>
 */
class AbstractJdbcSearchAdapterTest {

    /** 最小子类：关键词固定拼一个 kw 参数，相关度排序用固定表达式。 */
    private static class TestAdapter extends AbstractJdbcSearchAdapter {

        TestAdapter(NamedParameterJdbcTemplate jdbc) {
            super(jdbc);
        }

        @Override
        protected void appendKeywordClause(SearchQuery q, StringBuilder where, MapSqlParameterSource p) {
            where.append(" AND d.title LIKE :kw");
            p.addValue("kw", "%" + q.keyword() + "%");
        }

        @Override
        protected String relevanceOrder(SearchQuery q) {
            return "MATCH(d.title) AGAINST(:kw)";
        }
    }

    private NamedParameterJdbcTemplate jdbc;
    private TestAdapter adapter;

    @BeforeEach
    void setUp() {
        jdbc = mock(NamedParameterJdbcTemplate.class);
        adapter = new TestAdapter(jdbc);
    }

    private static SearchQuery query(String keyword, Long courseId, String tag, SearchSort sort,
                                     boolean unanswered, boolean bounty) {
        return new SearchQuery(keyword, courseId, tag, sort, unanswered, bounty, new PageRequest(1, 20));
    }

    private void stubTotal(long total) {
        when(jdbc.queryForObject(anyString(), any(MapSqlParameterSource.class), eq(Long.class))).thenReturn(total);
    }

    /** 让 hits 查询返回空列表，避免要构造 RowMapper 的结果。 */
    @SuppressWarnings("unchecked")
    private void stubHitsEmpty() {
        when(jdbc.query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class))).thenReturn(List.of());
    }

    private String capturedHitSql() {
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).query(sql.capture(), any(MapSqlParameterSource.class), any(RowMapper.class));
        return sql.getValue();
    }

    private MapSqlParameterSource capturedParams(int index) {
        ArgumentCaptor<MapSqlParameterSource> p = ArgumentCaptor.forClass(MapSqlParameterSource.class);
        verify(jdbc, times(index + 1)).queryForObject(anyString(), p.capture(), eq(Long.class));
        return p.getAllValues().get(index);
    }

    // ---------------- 过滤条件 ----------------

    @Test
    void alwaysExcludesDeletedDocuments() {
        stubTotal(0);
        stubHitsEmpty();

        adapter.search(query(null, null, null, SearchSort.NEWEST, false, false));

        assertThat(capturedHitSql()).contains("d.deleted = FALSE");
    }

    @Test
    void courseAndTagBecomeBoundParameters() {
        stubTotal(0);
        stubHitsEmpty();

        adapter.search(query(null, 3L, "redis", SearchSort.NEWEST, false, false));

        String sql = capturedHitSql();
        assertThat(sql).contains("d.course_id = :courseId");
        assertThat(sql).contains("t.tag = :tag");
        // 绝不能把值直接拼进 SQL
        assertThat(sql).doesNotContain("redis");
    }

    @Test
    void unansweredAndBountyFiltersAreAppended() {
        stubTotal(0);
        stubHitsEmpty();

        adapter.search(query(null, null, null, SearchSort.NEWEST, true, true));

        String sql = capturedHitSql();
        assertThat(sql).contains("d.answer_count = 0");
        assertThat(sql).contains("d.bounty_open = TRUE");
    }

    @Test
    void noFiltersMeansOnlyDeletedClause() {
        stubTotal(0);
        stubHitsEmpty();

        adapter.search(query(null, null, null, SearchSort.NEWEST, false, false));

        // 只看 WHERE 之后的部分——SELECT 列表里本来就有 d.course_id 这一列
        String sql = capturedHitSql();
        String where = sql.substring(sql.indexOf("WHERE"), sql.indexOf("ORDER BY"));
        assertThat(where).doesNotContain("course_id");
        assertThat(where).doesNotContain("bounty_open");
        assertThat(where).doesNotContain("answer_count");
        assertThat(where).contains("d.deleted = FALSE");
    }

    // ---------------- 排序 ----------------

    @Test
    void newestSortsByCreatedAtDesc() {
        stubTotal(0);
        stubHitsEmpty();

        adapter.search(query(null, null, null, SearchSort.NEWEST, false, false));

        assertThat(capturedHitSql()).contains("ORDER BY d.created_at DESC");
    }

    @Test
    void hotSortBreaksTiesByAnswersThenTime() {
        stubTotal(0);
        stubHitsEmpty();

        adapter.search(query(null, null, null, SearchSort.HOT, false, false));

        String sql = capturedHitSql();
        assertThat(sql).contains("d.score DESC, d.answer_count DESC, d.created_at DESC");
    }

    @Test
    void activeSortsByLastActivity() {
        stubTotal(0);
        stubHitsEmpty();

        adapter.search(query(null, null, null, SearchSort.ACTIVE, false, false));

        assertThat(capturedHitSql()).contains("d.last_activity_at DESC");
    }

    /** 相关度排序要把子类给的表达式放在最前，再以时间兜底。 */
    @Test
    void relevanceSortUsesSubclassExpressionThenTime() {
        stubTotal(0);
        stubHitsEmpty();

        adapter.search(query("redis", null, null, SearchSort.RELEVANCE, false, false));

        String sql = capturedHitSql();
        assertThat(sql).contains("MATCH(d.title) AGAINST(:kw) DESC, d.created_at DESC");
    }

    /** 所有查询都要有稳定的次级排序，否则翻页时同分行会重复或丢失。 */
    @Test
    void everyQueryHasStableTieBreaker() {
        stubTotal(0);
        stubHitsEmpty();

        adapter.search(query(null, null, null, SearchSort.NEWEST, false, false));

        assertThat(capturedHitSql()).contains("d.question_id DESC");
    }

    // ---------------- 分页 ----------------

    @Test
    void limitAndOffsetAreBound() {
        stubTotal(0);
        stubHitsEmpty();

        adapter.search(new SearchQuery(null, null, null, SearchSort.NEWEST, false, false, new PageRequest(3, 20)));

        MapSqlParameterSource p = capturedParams(0);
        assertThat(p.getValue("limit")).isEqualTo(20);
        // 第 3 页、每页 20 条 → offset 40
        assertThat(p.getValue("offset")).isEqualTo(40L);
    }

    @Test
    void totalCountIsPassedThrough() {
        stubTotal(41);
        stubHitsEmpty();

        PageResult<SearchHit> r = adapter.search(query(null, null, null, SearchSort.NEWEST, false, false));

        assertThat(r.total()).isEqualTo(41);
    }

    /** COUNT 返回 null 时按 0 处理，不能 NPE。 */
    @Test
    void nullCountFallsBackToZero() {
        when(jdbc.queryForObject(anyString(), any(MapSqlParameterSource.class), eq(Long.class))).thenReturn(null);
        stubHitsEmpty();

        PageResult<SearchHit> r = adapter.search(query(null, null, null, SearchSort.NEWEST, false, false));

        assertThat(r.total()).isZero();
    }

    // ---------------- 标签回填 ----------------

    /**
     * 空结果时不能去查标签表——那会发出 {@code IN ()} 这种非法 SQL。
     * 这是这批测试里最值得保留的一条：它保护的是「没有结果」这个最常见的情况。
     */
    @Test
    void emptyResultSkipsTagLookup() {
        stubTotal(0);
        stubHitsEmpty();

        adapter.search(query(null, null, null, SearchSort.NEWEST, false, false));

        // 只应有 1 次 query（查 hits），不该有第 2 次（查 tags）
        verify(jdbc, times(1)).query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class));
    }
}
