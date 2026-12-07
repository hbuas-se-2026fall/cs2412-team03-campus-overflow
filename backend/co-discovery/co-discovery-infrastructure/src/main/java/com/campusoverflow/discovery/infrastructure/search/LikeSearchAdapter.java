package com.campusoverflow.discovery.infrastructure.search;

import com.campusoverflow.discovery.domain.search.SearchQuery;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 退化实现：LIKE 模糊匹配（无相关度排序，数据量大时会全表扫描）。
 * 用于没有 ngram 的数据库，或作为课堂上“同一端口、两种适配器”的对照。启用：co.discovery.search.engine=like
 */
@Component
@ConditionalOnProperty(name = "co.discovery.search.engine", havingValue = "like")
public class LikeSearchAdapter extends AbstractJdbcSearchAdapter {

    public LikeSearchAdapter(NamedParameterJdbcTemplate jdbc) {
        super(jdbc);
    }

    @Override
    protected void appendKeywordClause(SearchQuery q, StringBuilder where, MapSqlParameterSource p) {
        List<String> terms = q.terms();
        for (int i = 0; i < terms.size(); i++) {
            String name = "kw" + i;
            // ESCAPE '\\' 显式声明转义符：否则 \_ 与 \% 是否生效取决于服务端 sql_mode
            // （开了 NO_BACKSLASH_ESCAPES 时反斜杠不再是转义符，通配符转义会全部失效）。
            where.append(" AND (d.title LIKE :").append(name).append(" ESCAPE '\\\\'")
                    .append(" OR d.body_text LIKE :").append(name).append(" ESCAPE '\\\\'").append(")");
            p.addValue(name, "%" + escapeLike(terms.get(i)) + "%");
        }
    }

    /**
     * 转义 LIKE 的通配符。
     *
     * <p>反斜杠必须<b>先</b>被替换，否则后面插入的转义反斜杠会被二次转义。
     * 例：{@code a\b} → {@code a\\b}，配合 ESCAPE '\\' 解析为字面量「a\b」。
     */
    private static String escapeLike(String term) {
        return term.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    @Override
    protected String relevanceOrder(SearchQuery q) {
        return null;
    }
}
