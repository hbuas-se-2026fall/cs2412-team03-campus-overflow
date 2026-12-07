package com.campusoverflow.discovery.infrastructure.search;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.campusoverflow.discovery.domain.search.SearchQuery;
import com.campusoverflow.discovery.domain.search.SearchSort;
import com.campusoverflow.shared.page.PageRequest;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/**
 * LIKE 退化搜索适配器：关键词打散成参数、通配符转义。
 *
 * <p>这里只测 {@code appendKeywordClause} 这一层——它不碰数据库，纯字符串与参数处理，
 * 而通配符转义正是最容易出错、又最容易被忽略的地方：转义错了不会报错，
 * 只会让用户搜「100%」返回全表。
 */
class LikeSearchAdapterTest {

    private LikeSearchAdapter adapter;

    @BeforeEach
    void setUp() {
        adapter = new LikeSearchAdapter(mock(NamedParameterJdbcTemplate.class));
    }

    /** 直接调用受保护的 appendKeywordClause，看它给 SQL 拼了什么、给参数放了什么。 */
    private MapSqlParameterSource keywordParam(String keyword) {
        SearchQuery q = new SearchQuery(keyword, null, null, SearchSort.NEWEST, false, false,
                new PageRequest(1, 20));
        StringBuilder where = new StringBuilder();
        MapSqlParameterSource p = new MapSqlParameterSource();
        adapter.appendKeywordClause(q, where, p);
        return p;
    }

    @Test
    void singleTermProducesOneLikeParameter() {
        var p = keywordParam("redis 缓存");

        // 「redis 缓存」按空白切成两个词条 → kw0、kw1
        assertThat(p.getValues().keySet()).contains("kw0", "kw1");
        assertThat((String) p.getValue("kw0")).isEqualTo("%redis%");
        assertThat((String) p.getValue("kw1")).isEqualTo("%缓存%");
    }

    @Test
    void termsAreWrappedWithWildcardsOnBothSides() {
        String pattern = (String) keywordParam("缓存击穿").getValue("kw0");

        assertThat(pattern).startsWith("%").endsWith("%");
    }

    // ---------------- 通配符转义 ----------------

    /** 用户搜「100%」时，% 必须被转义，否则 LIKE '%100%%' 会匹配所有以 100 开头的内容。 */
    @Test
    void percentIsEscaped() {
        String pattern = (String) keywordParam("100%").getValue("kw0");

        assertThat(pattern).isEqualTo("%100\\%%");
    }

    /** 下划线在 LIKE 里是「任意单字符」，不转义会让「a_c」匹配到「abc」。 */
    @Test
    void underscoreIsEscaped() {
        String pattern = (String) keywordParam("a_c").getValue("kw0");

        assertThat(pattern).isEqualTo("%a\\_c%");
    }

    @Test
    void multipleWildcardsAreAllEscaped() {
        String pattern = (String) keywordParam("a%b_c").getValue("kw0");

        assertThat(pattern).isEqualTo("%a\\%b\\_c%");
    }

    /** 正常字符不能被误伤。 */
    @Test
    void normalCharactersAreUntouched() {
        String pattern = (String) keywordParam("Spring Boot").getValue("kw0");

        assertThat(pattern).isEqualTo("%Spring%");
    }

    /**
     * 反斜杠必须被转义。
     *
     * <p>修复前：用户输入「a\b」拼出 {@code %a\b%}，MySQL 的 LIKE 把 {@code \b} 当成
     * 字面量 b，反斜杠丢失——搜「a\b」实际匹配的是「ab」。
     * 修复后：转义成 {@code %a\\b%}，配合 ESCAPE '\\' 解析为字面量「a\b」。
     */
    @Test
    void backslashIsEscaped() {
        String pattern = (String) keywordParam("a\\b").getValue("kw0");

        assertThat(pattern).isEqualTo("%a\\\\b%");
    }

    /** 反斜杠要最先转义，否则它会把后面插入的转义符再吃掉一层。 */
    @Test
    void backslashIsEscapedBeforeOtherWildcards() {
        String pattern = (String) keywordParam("a\\%b").getValue("kw0");

        // 原文 a \% b → 先转 \ → a\\%b → 再转 % → a\\\%b
        assertThat(pattern).isEqualTo("%a\\\\\\%b%");
    }

    /** SQL 必须显式声明转义符，否则 \% 是否生效取决于服务端 sql_mode。 */
    @Test
    void sqlDeclaresEscapeClause() {
        SearchQuery q = new SearchQuery("redis", null, null, SearchSort.NEWEST, false, false,
                new PageRequest(1, 20));
        StringBuilder where = new StringBuilder();
        MapSqlParameterSource p = new MapSqlParameterSource();

        adapter.appendKeywordClause(q, where, p);

        // title 和 body_text 两处 LIKE 都要带 ESCAPE
        assertThat(where.toString()).contains("d.title LIKE :kw0 ESCAPE '\\\\'");
        assertThat(where.toString()).contains("d.body_text LIKE :kw0 ESCAPE '\\\\'");
    }
}
