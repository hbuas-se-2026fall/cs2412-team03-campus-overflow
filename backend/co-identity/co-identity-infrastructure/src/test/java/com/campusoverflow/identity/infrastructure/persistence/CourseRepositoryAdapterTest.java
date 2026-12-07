package com.campusoverflow.identity.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.campusoverflow.identity.domain.Course;
import com.campusoverflow.identity.domain.CourseMember;
import com.campusoverflow.identity.domain.CourseRole;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * 课程仓储适配器：新建/查询/成员管理，以及「课程创建后字段不可变」这条业务约束。
 */
class CourseRepositoryAdapterTest {

    private static final Instant NOW = Instant.parse("2026-11-10T08:00:00Z");

    private CourseJpaRepository courses;
    private CourseMemberJpaRepository members;
    private CourseRepositoryAdapter adapter;

    @BeforeEach
    void setUp() {
        courses = mock(CourseJpaRepository.class);
        members = mock(CourseMemberJpaRepository.class);
        adapter = new CourseRepositoryAdapter(courses, members);
    }

    private static Course newCourse() {
        // 用 reconstitute(id=null) 造「还没落库」的课程；create() 需要真实 Actor 且会校验角色
        return Course.reconstitute(null, "CS2412", "软件工程实践", "2026-FALL", 9L, NOW);
    }

    private static void setId(Object target, long id) {
        try {
            var f = target.getClass().getDeclaredField("id");
            f.setAccessible(true);
            f.set(target, id);
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException(ex);
        }
    }

    // ---------------- 课程 ----------------

    @Test
    void saveNewCourseAssignsGeneratedId() throws Exception {
        CourseJpaEntity saved = new CourseJpaEntity("CS2412", "软件工程实践", "2026-FALL", 9L, NOW);
        setId(saved, 77L);
        when(courses.save(any(CourseJpaEntity.class))).thenReturn(saved);
        Course c = newCourse();

        adapter.save(c);

        assertThat(c.id()).isEqualTo(77L);
    }

    /** 课程创建后字段不可变：已存在 id 的课程再 save 时不应写库。 */
    @Test
    void savingAnExistingCourseIsANoOp() {
        Course c = Course.reconstitute(5L, "CS2412", "软件工程实践", "2026-FALL", 9L, NOW);

        Course out = adapter.save(c);

        assertThat(out).isSameAs(c);
        verify(courses, never()).save(any(CourseJpaEntity.class));
    }

    @Test
    void findByIdAndFindAllMapFields() throws Exception {
        CourseJpaEntity e = new CourseJpaEntity("CS2412", "软件工程实践", "2026-FALL", 9L, NOW);
        setId(e, 5L);
        when(courses.findById(5L)).thenReturn(Optional.of(e));
        when(courses.findAll(any(org.springframework.data.domain.Sort.class))).thenReturn(List.of(e));

        Course c = adapter.findById(5L).orElseThrow();

        assertThat(c.id()).isEqualTo(5L);
        assertThat(c.code()).isEqualTo("CS2412");
        assertThat(c.name()).isEqualTo("软件工程实践");
        assertThat(c.term()).isEqualTo("2026-FALL");
        assertThat(c.teacherId()).isEqualTo(9L);
        assertThat(adapter.findAll()).hasSize(1);
    }

    @Test
    void findByIdReturnsEmptyWhenAbsent() {
        when(courses.findById(404L)).thenReturn(Optional.empty());

        assertThat(adapter.findById(404L)).isEmpty();
    }

    @Test
    void existsByCodeAndTermDelegates() {
        when(courses.existsByCodeAndTerm("CS2412", "2026-FALL")).thenReturn(true);

        assertThat(adapter.existsByCodeAndTerm("CS2412", "2026-FALL")).isTrue();
    }

    // ---------------- 课程成员 ----------------

    @Test
    void saveMemberCreatesWhenAbsentAndCopiesRole() {
        when(members.findByCourseIdAndUserId(5L, 42L)).thenReturn(Optional.empty());
        CourseMember m = CourseMember.student(5L, 42L, NOW);

        adapter.saveMember(m);

        verify(members).save(any(CourseMemberJpaEntity.class));
    }

    /** 已存在的成员改角色时走「查到再改」，不能当新行插（会撞唯一键）。 */
    @Test
    void saveMemberUpdatesExistingRow() {
        CourseMemberJpaEntity existing = new CourseMemberJpaEntity(5L, 42L, "STUDENT", NOW);
        when(members.findByCourseIdAndUserId(5L, 42L)).thenReturn(Optional.of(existing));
        CourseMember m = CourseMember.teacher(5L, 42L, NOW);

        adapter.saveMember(m);

        assertThat(existing.getRole()).isEqualTo("TEACHER");
        verify(members).save(existing);
    }

    @Test
    void findMemberMapsRoleBack() {
        CourseMemberJpaEntity e = new CourseMemberJpaEntity(5L, 42L, "TEACHER", NOW);
        when(members.findByCourseIdAndUserId(5L, 42L)).thenReturn(Optional.of(e));

        CourseMember m = adapter.findMember(5L, 42L).orElseThrow();

        assertThat(m.courseId()).isEqualTo(5L);
        assertThat(m.userId()).isEqualTo(42L);
        assertThat(m.role()).isEqualTo(CourseRole.TEACHER);
        assertThat(m.joinedAt()).isEqualTo(NOW);
    }

    @Test
    void findMembersAndMembershipsOfUser() {
        when(members.findByCourseId(5L))
                .thenReturn(List.of(new CourseMemberJpaEntity(5L, 1L, "STUDENT", NOW)));
        when(members.findByUserId(42L))
                .thenReturn(List.of(new CourseMemberJpaEntity(5L, 42L, "TEACHER", NOW)));

        assertThat(adapter.findMembers(5L)).hasSize(1);
        assertThat(adapter.findMembershipsOfUser(42L)).hasSize(1);
    }
}
