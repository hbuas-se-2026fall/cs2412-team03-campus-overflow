package com.campusoverflow.identity.infrastructure.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.campusoverflow.identity.domain.User;
import com.campusoverflow.identity.domain.UserRepository;
import com.campusoverflow.identity.domain.UserStatus;
import com.campusoverflow.shared.security.Role;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * 认证相关的适配层：安全主体、密码哈希、UserDetailsService。
 *
 * <p>重点不在「能不能登录成功」，而在几处容易出错的安全语义：
 * 角色前缀必须是 ROLE_、口令哈希在认证后必须擦除、被停用的账号必须不可登录。
 */
class SecurityComponentsTest {

    private static final Instant NOW = Instant.parse("2026-11-10T08:00:00Z");

    private static User user(UserStatus status) {
        return User.reconstitute(5L, "230593641", "Ryan Liu", "student@example.edu.cn",
                "$2a$10$hash", Role.STUDENT, status, true, "计算机工程学院", "软件工程 2401", NOW, 0);
    }

    // ---------------- SecurityUser ----------------

    @Test
    void authoritiesCarryRolePrefix() {
        SecurityUser u = new SecurityUser(5L, "230593641", "hash", "Ryan Liu", Role.TEACHER, true);

        assertThat(u.getAuthorities())
                .extracting(Object::toString)
                .containsExactly("ROLE_TEACHER");
        assertThat(u.getUserId()).isEqualTo(5L);
        assertThat(u.getUsername()).isEqualTo("230593641");
        assertThat(u.isEnabled()).isTrue();
    }

    /** 认证成功后框架会调用这个方法；口令哈希不能残留在会话对象里。 */
    @Test
    void eraseCredentialsRemovesPasswordHash() {
        SecurityUser u = new SecurityUser(5L, "230593641", "hash", "Ryan Liu", Role.STUDENT, true);
        assertThat(u.getPassword()).isEqualTo("hash");

        u.eraseCredentials();

        assertThat(u.getPassword()).isNull();
    }

    @Test
    void toActorCarriesIdDisplayNameAndRole() {
        SecurityUser u = new SecurityUser(5L, "230593641", "hash", "Ryan Liu", Role.STUDENT, true);

        var actor = u.toActor();

        assertThat(actor.userId()).isEqualTo(5L);
        assertThat(actor.displayName()).isEqualTo("Ryan Liu");
        assertThat(actor.role()).isEqualTo(Role.STUDENT);
    }

    // ---------------- BCryptPasswordHasher ----------------

    @Test
    void hasherDelegatesToEncoder() {
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        when(encoder.encode("raw")).thenReturn("hashed");
        when(encoder.matches("raw", "hashed")).thenReturn(true);
        BCryptPasswordHasher hasher = new BCryptPasswordHasher(encoder);

        assertThat(hasher.hash("raw")).isEqualTo("hashed");
        assertThat(hasher.matches("raw", "hashed")).isTrue();
    }

    /** 用真实的 BCrypt 验证「哈希不可逆、能验回」——这条不 mock，才有意义。 */
    @Test
    void realBcryptEncoderRoundTripsAndIsSalted() {
        BCryptPasswordHasher hasher = new BCryptPasswordHasher(new IdentitySecurityBeans().passwordEncoder());

        String h1 = hasher.hash("Passw0rd!");
        String h2 = hasher.hash("Passw0rd!");

        assertThat(h1).isNotEqualTo(h2);          // 每次加盐不同
        assertThat(h1).doesNotContain("Passw0rd!"); // 哈希里不能出现明文
        assertThat(hasher.matches("Passw0rd!", h1)).isTrue();
        assertThat(hasher.matches("wrong", h1)).isFalse();
    }

    // ---------------- DbUserDetailsService ----------------

    @Test
    void loadUserByUsernameReturnsActiveUser() {
        UserRepository users = mock(UserRepository.class);
        when(users.findByUsername("230593641")).thenReturn(Optional.of(user(UserStatus.ACTIVE)));

        var details = new DbUserDetailsService(users).loadUserByUsername("230593641");

        assertThat(details).isInstanceOf(SecurityUser.class);
        assertThat(details.getUsername()).isEqualTo("230593641");
        assertThat(details.isEnabled()).isTrue();
    }

    /** 被停用的账号必须 enabled=false，否则 Spring Security 会放它进来。 */
    @Test
    void disabledAccountIsNotEnabled() {
        UserRepository users = mock(UserRepository.class);
        when(users.findByUsername("230593641")).thenReturn(Optional.of(user(UserStatus.DISABLED)));

        var details = new DbUserDetailsService(users).loadUserByUsername("230593641");

        assertThat(details.isEnabled()).isFalse();
    }

    @Test
    void unknownUsernameThrowsUsernameNotFound() {
        UserRepository users = mock(UserRepository.class);
        when(users.findByUsername("nobody")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> new DbUserDetailsService(users).loadUserByUsername("nobody"))
                .isInstanceOf(UsernameNotFoundException.class);
    }
}
