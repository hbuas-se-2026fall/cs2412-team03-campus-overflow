package com.campusoverflow.qa.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/** 标签使用计数 UPSERT 的批量参数与空输入短路测试。 */
@ExtendWith(MockitoExtension.class)
class JdbcTagRepositoryTest {

    @Mock private NamedParameterJdbcTemplate jdbc;

    @Test
    void adjustUsageBatchUpsertsEachTagWithDelta() {
        when(jdbc.batchUpdate(anyString(), any(MapSqlParameterSource[].class)))
                .thenReturn(new int[] {1, 1});

        new JdbcTagRepository(jdbc).adjustUsage(List.of("java", "redis"), 1);

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<MapSqlParameterSource[]> batch =
                ArgumentCaptor.forClass(MapSqlParameterSource[].class);
        verify(jdbc).batchUpdate(sql.capture(), batch.capture());
        assertThat(sql.getValue()).contains("ON DUPLICATE KEY UPDATE");
        assertThat(batch.getValue()).hasSize(2);
        assertThat(batch.getValue()[0].getValue("name")).isEqualTo("java");
        assertThat(batch.getValue()[0].getValue("delta")).isEqualTo(1);
        assertThat(batch.getValue()[1].getValue("name")).isEqualTo("redis");
    }

    @Test
    void adjustUsageSupportsNegativeDelta() {
        new JdbcTagRepository(jdbc).adjustUsage(List.of("java"), -1);

        ArgumentCaptor<MapSqlParameterSource[]> batch =
                ArgumentCaptor.forClass(MapSqlParameterSource[].class);
        verify(jdbc).batchUpdate(anyString(), batch.capture());
        assertThat(batch.getValue()[0].getValue("delta")).isEqualTo(-1);
    }

    @Test
    void adjustUsageShortCircuitsOnNullEmptyOrZeroDelta() {
        JdbcTagRepository repository = new JdbcTagRepository(jdbc);

        repository.adjustUsage(null, 1);
        repository.adjustUsage(List.of(), 1);
        repository.adjustUsage(List.of("java"), 0);

        verifyNoInteractions(jdbc);
        verify(jdbc, never()).batchUpdate(anyString(), any(MapSqlParameterSource[].class));
    }
}
