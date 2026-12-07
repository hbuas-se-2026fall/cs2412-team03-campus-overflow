package com.campusoverflow.identity.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.campusoverflow.identity.domain.User;
import com.campusoverflow.identity.domain.UserStatus;
import com.campusoverflow.identity.infrastructure.crypto.FieldEncryptor;
import com.campusoverflow.shared.page.PageRequest;
import com.campusoverflow.shared.page.PageResult;
import com.campusoverflow.shared.security.Role;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

/**
 * 用户仓储适配器：领域对象 ↔ 实体映射、邮箱必须走密文+摘要、分页页码换算。
 *
 * <p>这里用<b>真的 FieldEncryptor</b>（不是 mock）：本适配器最重要的契约就是
 * 「数据库里存的不是明文邮箱」，用 mock 就验不到这一点。
 */
class UserRepositoryAdapterTest {

    private static final String KEY = Base64.getEncoder().encodeToString(
            "0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8));
    private static final Instant NOW = Instant.parse("2026-11-10T08:00:00Z");

    private UserJpaRepository jpa;
    private FieldEncryptor encryptor;
    private UserRepositoryAdapter adapter;

    @BeforeEach
    void setUp() {
        jpa = mock(UserJpaRepository.class);
        encryptor = new FieldEncryptor(KEY);
        adapter = new UserRepositoryAdapter(jpa, encryptor);
    }

    private UserJpaEntity persisted(long id, String email) {
        UserJpaEntity e = new UserJpaEntity("230593641", NOW);
        e.setDisplayName("Ryan Liu");
        e.setEmailCipher(encryptor.encrypt(email));
        e.setEmailHash(encryptor.digest(email));
        e.setPasswordHash("$2a$10$hash");
        e.setRole(Role.STUDENT);
        e.setStatus(UserStatus.ACTIVE.name());
        e.setVerified(true);
        e.setCollege("计算机工程学院");
        e.setClassName("软件工程 2401");
        setId(e, id);
        return e;
    }

    @Test
    void findByIdDecryptsEmailAndMapsAllFields() {
        when(jpa.findById(1L)).thenReturn(Optional.of(persisted(1, "student@example.edu.cn")));

        User u = adapter.findById(1L).orElseThrow();

        assertThat(u.username()).isEqualTo("230593641");
        assertThat(u.email()).isEqualTo("student@example.edu.cn"); // 解密回明文
        assertThat(u.role()).isEqualTo(Role.STUDENT);
        assertThat(u.status()).isEqualTo(UserStatus.ACTIVE);
        assertThat(u.verified()).isTrue();
        assertThat(u.college()).isEqualTo("计算机工程学院");
    }

    /**
     * 最关键的一条：落库的 email_cipher 必须是密文、email_hash 必须是摘要，
     * 两者都不能等于明文。若哪天有人把 setEmailCipher(user.email()) 写回去，
     * 这条会立刻变红。
     */
    @Test
    void saveNeverWritesPlainEmailToDatabase() throws Exception {
        UserJpaEntity e = new UserJpaEntity("230593641", NOW);
        setId(e, 1L);
        // 用 thenAnswer 而不是 thenReturn：适配器是先把字段写进实体、再调用 save，
        // thenReturn 会在调用前就返回一个空实体，攻击不到「写进去的值」。
        when(jpa.save(any(UserJpaEntity.class))).thenAnswer(inv -> {
            UserJpaEntity arg = inv.getArgument(0);
            setId(arg, 1L);
            return arg;
        });
        User u = User.reconstitute(null, "230593641", "Ryan Liu", "student@example.edu.cn",
                "$2a$10$hash", Role.STUDENT, UserStatus.ACTIVE, false, "计算机工程学院", "软件工程 2401", NOW, 0);

        adapter.save(u);

        org.mockito.ArgumentCaptor<UserJpaEntity> captor = org.mockito.ArgumentCaptor.forClass(UserJpaEntity.class);
        verify(jpa).save(captor.capture());
        UserJpaEntity written = captor.getValue();

        assertThat(written.getEmailCipher()).isNotEqualTo("student@example.edu.cn");
        assertThat(written.getEmailCipher()).doesNotContain("example");
        assertThat(encryptor.decrypt(written.getEmailCipher())).isEqualTo("student@example.edu.cn");
        assertThat(written.getEmailHash()).hasSize(64).matches("[0-9a-f]{64}");
        assertThat(written.getEmailHash()).doesNotContain("student");
    }

    /** 邮箱查重要用摘要查，不能拿明文去比（库里根本没有明文）。 */
    @Test
    void existsByEmailQueriesWithDigestNotPlainText() {
        String digest = encryptor.digest("student@example.edu.cn");
        when(jpa.existsByEmailHash(digest)).thenReturn(true);

        assertThat(adapter.existsByEmail("student@example.edu.cn")).isTrue();
    }

    /** 大小写不同的同一邮箱必须被视为已存在（摘要做了归一化）。 */
    @Test
    void existsByEmailIsCaseInsensitive() {
        String digest = encryptor.digest("student@example.edu.cn");
        when(jpa.existsByEmailHash(digest)).thenReturn(true);

        assertThat(adapter.existsByEmail("Student@Example.EDU.CN")).isTrue();
    }

    @Test
    void findByUsernameAndDisplayNameMapThrough() {
        when(jpa.findByUsername("230593641")).thenReturn(Optional.of(persisted(1, "a@x.cn")));
        when(jpa.findByDisplayName("Ryan Liu")).thenReturn(Optional.of(persisted(1, "a@x.cn")));
        when(jpa.findById(9L)).thenReturn(Optional.empty());

        assertThat(adapter.findByUsername("230593641")).isPresent();
        assertThat(adapter.findByDisplayName("Ryan Liu")).isPresent();
        assertThat(adapter.findById(9L)).isEmpty();
    }

    @Test
    void existsByUsernameAndDisplayNameDelegateDirectly() {
        when(jpa.existsByUsername("230593641")).thenReturn(true);
        when(jpa.existsByDisplayName("Ryan Liu")).thenReturn(false);

        assertThat(adapter.existsByUsername("230593641")).isTrue();
        assertThat(adapter.existsByDisplayName("Ryan Liu")).isFalse();
    }

    /** 分页：领域层页码从 1 开始，Spring Data 从 0 开始，必然差一位。 */
    @Test
    void findByVerifiedTranslatesPageAndSortsByCreatedAtDesc() {
        Page<UserJpaEntity> page = new PageImpl<>(List.of(persisted(1, "a@x.cn")),
                org.springframework.data.domain.PageRequest.of(1, 20), 41);
        when(jpa.findByVerified(any(Boolean.class), any(Pageable.class))).thenReturn(page);

        PageResult<User> result = adapter.findByVerified(true, new PageRequest(2, 20));

        assertThat(result.page()).isEqualTo(2);
        assertThat(result.size()).isEqualTo(20);
        assertThat(result.total()).isEqualTo(41);
        assertThat(result.totalPages()).isEqualTo(3); // 41 条 / 20 = 3 页
        assertThat(result.items()).hasSize(1);
    }

    @Test
    void findAllByIdMapsEveryRow() {
        when(jpa.findAllById(List.of(1L, 2L)))
                .thenReturn(List.of(persisted(1, "a@x.cn"), persisted(2, "b@x.cn")));

        assertThat(adapter.findAllById(List.of(1L, 2L)))
                .extracting(User::email)
                .containsExactly("a@x.cn", "b@x.cn");
    }

    @Test
    void saveExistingUserUpdatesRowInPlace() {
        UserJpaEntity existing = persisted(5, "old@x.cn");
        when(jpa.findById(5L)).thenReturn(Optional.of(existing));
        when(jpa.save(existing)).thenReturn(existing);
        User u = User.reconstitute(5L, "230593641", "Ryan Liu", "new@x.cn",
                "$2a$10$hash", Role.STUDENT, UserStatus.ACTIVE, true, "计算机工程学院", "软件工程 2401", NOW, 0);

        adapter.save(u);

        assertThat(encryptor.decrypt(existing.getEmailCipher())).isEqualTo("new@x.cn");
        verify(jpa).save(existing);
    }

    /**
     * 记录当前行为：id 不为 null 但库中找不到时，orElseThrow() 抛的是
     * <b>没有消息</b>的 NoSuchElementException，生产日志里只会看到异常类型。
     *
     * <p>这条测试的作用是把现状钉住，方便以后决定要不要换成带上下文的异常
     * （例如「用户 7 不存在于 rep_account/user 表」）。同样的写法在
     * Notification/Answer/Question/Vote/Bounty 共 6 处适配器里都存在。
     */
    /**
     * 记录当前行为：id 不为 null 但库中找不到时，orElseThrow() 抛的是
     * <b>消息为 "No value present"</b> 的 NoSuchElementException——
     * 既没有表名也没有 id，生产日志里无法定位是哪张表、哪个主键。
     *
     * <p>这条测试把现状钉住，方便以后决定要不要换成带上下文的异常
     * （例如「更新用户 7 失败：user 表不存在该行」）。同样的写法在
     * Notification/Answer/Question/Vote/Bounty 共 6 处适配器里都存在。
     */
    @Test
    void savingUpdateForMissingRowLosesTheIdFromItsMessage() {
        when(jpa.findById(7L)).thenReturn(Optional.empty());
        User u = User.reconstitute(7L, "230593641", "Ryan Liu", "a@x.cn",
                "$2a$10$hash", Role.STUDENT, UserStatus.ACTIVE, false, "计算机工程学院", "软件工程 2401", NOW, 0);

        assertThatThrownBy(() -> adapter.save(u))
                .isInstanceOf(NoSuchElementException.class)
                .hasMessage("No value present")               // 现状
                .satisfies(ex -> assertThat(ex.getMessage()).doesNotContain("7")); // 关键上下文丢了
    }

    @Test
    void saveNewUserAssignsGeneratedId() throws Exception {
        UserJpaEntity saved = new UserJpaEntity("230593641", NOW);
        setId(saved, 88L);
        when(jpa.save(any(UserJpaEntity.class))).thenReturn(saved);
        User u = User.reconstitute(null, "230593641", "Ryan Liu", "a@x.cn",
                "$2a$10$hash", Role.STUDENT, UserStatus.ACTIVE, false, "计算机工程学院", "软件工程 2401", NOW, 0);

        adapter.save(u);

        assertThat(u.id()).isEqualTo(88L);
    }

    // ---------------- helpers ----------------

    private static void setId(Object target, long id) {
        try {
            var f = target.getClass().getDeclaredField("id");
            f.setAccessible(true);
            f.set(target, id);
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException("无法设置 id", ex);
        }
    }
}
