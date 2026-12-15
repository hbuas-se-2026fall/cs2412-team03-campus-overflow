package com.campusoverflow.qa.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.campusoverflow.qa.domain.TargetType;
import com.campusoverflow.qa.domain.Vote;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

class VoteAndTagRepositoryAdapterTest {

    private final VoteJpaRepository voteJpa = mock(VoteJpaRepository.class);
    private final VoteRepositoryAdapter votes = new VoteRepositoryAdapter(voteJpa);
    private final NamedParameterJdbcTemplate namedJdbc = mock(NamedParameterJdbcTemplate.class);
    private final JdbcTagRepository tags = new JdbcTagRepository(namedJdbc);
    private final Instant now = Instant.parse("2026-12-01T00:00:00Z");

    @Test
    void findMapsStoredValueAndType() {
        VoteJpaEntity e = new VoteJpaEntity(7L, TargetType.QUESTION.name(), 42L);
        e.setValue(-1);
        e.setUpdatedAt(now);
        when(voteJpa.findByVoterIdAndTargetTypeAndTargetId(7L, "QUESTION", 42L)).thenReturn(Optional.of(e));

        Vote v = votes.find(7L, TargetType.QUESTION, 42L).orElseThrow();

        assertThat(v.voterId()).isEqualTo(7L);
        assertThat(v.targetType()).isEqualTo(TargetType.QUESTION);
        assertThat(v.targetId()).isEqualTo(42L);
        assertThat(v.value()).isEqualTo(-1);
        assertThat(v.id()).isNull();
    }

    @Test
    void findReturnsEmptyWhenNoVoteExists() {
        when(voteJpa.findByVoterIdAndTargetTypeAndTargetId(any(Long.class), anyString(), any(Long.class)))
                .thenReturn(Optional.empty());
        assertThat(votes.find(1L, TargetType.ANSWER, 2L)).isEmpty();
    }

    @Test
    void saveOnNewVotePersistsValueAndUpdatedAtButNotRowId() {
        Vote v = Vote.cast(7L, 99L, TargetType.QUESTION, 42L, 1, now);
        when(voteJpa.save(any(VoteJpaEntity.class))).thenAnswer(inv -> {
            VoteJpaEntity entity = inv.getArgument(0);
            setId(entity, 99L);
            return entity;
        });

        votes.save(v);

        ArgumentCaptor<VoteJpaEntity> captor = ArgumentCaptor.forClass(VoteJpaEntity.class);
        verify(voteJpa).save(captor.capture());
        VoteJpaEntity persisted = captor.getValue();
        assertThat(persisted.getVoterId()).isEqualTo(7L);
        assertThat(persisted.getTargetType()).isEqualTo("QUESTION");
        assertThat(persisted.getTargetId()).isEqualTo(42L);
        assertThat(persisted.getValue()).isEqualTo(1);
        assertThat(persisted.getUpdatedAt()).isEqualTo(now);
        // 新建投票不应回填行 id：存储层未分配时，领域对象不能凭空获得 id
        verify(voteJpa, never()).findById(any(Long.class));
        assertThat(v.id()).isEqualTo(99L);
    }

    @Test
    void saveOnExistingVoteUpdatesInPlaceAndKeepsIdentity() {
        Vote v = Vote.reconstitute(5L, 7L, TargetType.QUESTION, 42L, 1, now);
        v.change(-1, now.plusSeconds(60));
        VoteJpaEntity existing = new VoteJpaEntity(7L, "QUESTION", 42L);
        setId(existing, 5L);
        when(voteJpa.findById(5L)).thenReturn(Optional.of(existing));
        when(voteJpa.save(existing)).thenReturn(existing);

        votes.save(v);

        assertThat(existing.getValue()).isEqualTo(-1);
        assertThat(existing.getUpdatedAt()).isEqualTo(now.plusSeconds(60));
        assertThat(v.id()).isEqualTo(5L);
    }

    @Test
    void saveOnMissingRowFailsLoudlyInsteadOfSilentlyInserting() {
        Vote v = Vote.reconstitute(5L, 7L, TargetType.QUESTION, 42L, 1, now);
        when(voteJpa.findById(5L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> votes.save(v)).isInstanceOf(NoSuchElementException.class);
        verify(voteJpa, never()).save(any(VoteJpaEntity.class));
    }

    @Test
    void deleteOnlyTouchesPersistedVotes() {
        votes.delete(Vote.cast(7L, 99L, TargetType.QUESTION, 42L, 1, now));
        verify(voteJpa, never()).deleteById(any(Long.class));

        votes.delete(Vote.reconstitute(5L, 7L, TargetType.QUESTION, 42L, 1, now));
        verify(voteJpa).deleteById(5L);
    }

    @Test
    void tagAdjustmentSkipsEmptyInputAndZeroDelta() {
        tags.adjustUsage(null, 1);
        tags.adjustUsage(List.of(), 1);
        tags.adjustUsage(List.of("java"), 0);
        verify(namedJdbc, never()).batchUpdate(anyString(), any(MapSqlParameterSource[].class));
    }

    @Test
    void tagAdjustmentIssuesOneUpsertPerTagWithDelta() {
        tags.adjustUsage(List.of("java", "redis"), 2);

        ArgumentCaptor<MapSqlParameterSource[]> captor = ArgumentCaptor.forClass(MapSqlParameterSource[].class);
        verify(namedJdbc).batchUpdate(anyString(), captor.capture());
        MapSqlParameterSource[] batch = captor.getValue();
        assertThat(batch).hasSize(2);
        assertThat(values(batch[0])).containsEntry("name", "java").containsEntry("delta", 2);
        assertThat(values(batch[1])).containsEntry("name", "redis").containsEntry("delta", 2);
    }

    @Test
    void negativeTagDeltaIsPassedThroughSoTheSqlCheckCanClampIt() {
        tags.adjustUsage(List.of("java"), -3);

        ArgumentCaptor<MapSqlParameterSource[]> captor = ArgumentCaptor.forClass(MapSqlParameterSource[].class);
        verify(namedJdbc).batchUpdate(anyString(), captor.capture());
        assertThat(values(captor.getValue()[0])).containsEntry("delta", -3);
    }

    private static java.util.Map<String, Object> values(MapSqlParameterSource source) {
        return source.getValues();
    }

    /** 反射写入自增主键，模拟 JPA 保存后回填 id（实体没有公开 setter）。 */
    private static void setId(VoteJpaEntity entity, Long id) {
        try {
            java.lang.reflect.Field field = VoteJpaEntity.class.getDeclaredField("id");
            field.setAccessible(true);
            field.set(entity, id);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
