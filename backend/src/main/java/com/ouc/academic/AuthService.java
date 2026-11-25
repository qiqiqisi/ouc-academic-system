package com.ouc.academic;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class AuthService {
    static final String SESSION = "ouc.identity";
    static final String ENROLLMENT = "ouc.enrollment";
    static final String READY = "AUTHENTICATED";
    static final String PASSWORD = "PASSWORD_CHANGE_REQUIRED";
    static final String VERIFY = "MFA_REQUIRED";
    static final String ENROLL = "TOTP_ENROLLMENT_REQUIRED";
    static final Set<String> ROLES = Set.of("ADMIN", "TEACHER", "STUDENT");

    record Session(long id, long version, String state, String role, boolean mfa, Instant expires) {}
    record Identity(String accountId, String username, List<String> roles, String activeRole, String state) {}
    record Enrollment(String secret, String otpauthUri, String qrImage) {}

    private final Accounts accounts;
    private final Credentials credentials;
    AuthService(Accounts accounts, Credentials credentials) {
        this.accounts = accounts;
        this.credentials = credentials;
    }

    void requireBootstrapAvailable() {
        if (accounts.exists("""
                SELECT COUNT(*) FROM sys_account_role ar JOIN sys_role r USING(role_id) WHERE r.role_code='ADMIN'
                """)) throw ApiError.conflict("ADMIN_EXISTS", "系统已有管理者，请直接登录。");
    }

    @Transactional
    public void bootstrap(String username, String password) {
        username = credentials.username(username);
        String hash = credentials.hash(password, true);
        accounts.lockAnchor();
        if (accounts.anyAdmins(false)) throw ApiError.conflict("ADMIN_EXISTS", "系统已有管理者，请直接登录。");
        long id = accounts.create(username, hash);
        accounts.addRole(id, "ADMIN");
        accounts.audit(id, "BOOTSTRAP_ADMIN", "ACCOUNT", Long.toString(id), true, null);
    }

    @Transactional(noRollbackFor = ApiError.class)
    public Session login(String username, String password) {
        Accounts.Account account;
        try {
            account = accounts.byUsername(credentials.username(username));
        } catch (ApiError error) {
            account = null;
        }
        boolean match = credentials.matches(password, account == null ? null : account.hash());
        boolean locked = account != null && isLocked(account);
        if (account == null || !"ACTIVE".equals(account.status()) || locked || !match) {
            attemptFailed(account, "LOGIN", locked);
            throw loginError();
        }
        var roles = accounts.usableRoles(account);
        if (roles.isEmpty()) {
            accounts.audit(account.id(), "LOGIN", "ACCOUNT", null, false, "NO_ROLE");
            throw new ApiError(403, "NO_ROLE", "此账号暂无可用角色，请联系管理者。");
        }
        Session session = advance(account, roles, false, Instant.now().plus(Duration.ofMinutes(5)));
        if (READY.equals(session.state())) successfulLogin(account.id());
        return session;
    }

    @Transactional(noRollbackFor = ApiError.class)
    public Session verify(Session session, String code, byte[] enrollment) {
        boolean enrolling = ENROLL.equals(session.state());
        if (!enrolling && !VERIFY.equals(session.state())) throw ApiError.denied();
        Accounts.Account account = valid(session, true);
        if (isLocked(account)) throw loginError();
        if (enrolling && enrollment == null) throw ApiError.bad("请先生成验证器二维码。");
        byte[] secret = enrolling ? enrollment : credentials.decrypt(account.id(), account.encryptedSecret());
        Long step = credentials.matchStep(secret, code, account.lastStep());
        if (step == null) {
            attemptFailed(account, enrolling ? "TOTP_ENROLL" : "MFA_VERIFY", false);
            throw ApiError.bad("验证码无效或已使用，请输入验证器中的新验证码。");
        }
        if (enrolling) {
            accounts.update("""
                    UPDATE sys_account SET totp_enabled=1,totp_secret_encrypted=?,totp_last_used_step=?,
                    auth_version=auth_version+1 WHERE account_id=?
                    """, credentials.encrypt(account.id(), secret), step, account.id());
        } else {
            accounts.update("UPDATE sys_account SET totp_last_used_step=? WHERE account_id=?", step, account.id());
        }
        accounts.audit(account.id(), enrolling ? "TOTP_ENROLL" : "MFA_VERIFY", "ACCOUNT",
                Long.toString(account.id()), true, null);
        account = accounts.byId(account.id(), false);
        Session next = advance(account, accounts.usableRoles(account), true, session.expires());
        if (READY.equals(next.state())) successfulLogin(account.id());
        return next;
    }

    @Transactional(noRollbackFor = ApiError.class)
    public Session changePassword(Session session, String current, String next) {
        if (!List.of(READY, PASSWORD).contains(session.state())) throw ApiError.denied();
        Accounts.Account account = valid(session, true);
        if (isLocked(account)) throw loginError();
        if (!credentials.matches(current, account.hash())) {
            attemptFailed(account, "PASSWORD_CHANGE", false);
            throw ApiError.bad("当前密码不正确。");
        }
        if (current.equals(next)) throw ApiError.bad("新密码须与当前密码不同。");
        var roles = accounts.usableRoles(account);
        String hash = credentials.hash(next, roles.contains("ADMIN"));
        accounts.update("""
                UPDATE sys_account SET password_hash=?,must_change_password=0,auth_version=auth_version+1,
                failed_login_count=0,locked_until=NULL WHERE account_id=?
                """, hash, account.id());
        accounts.audit(account.id(), "PASSWORD_CHANGE", "ACCOUNT", Long.toString(account.id()), true, null);
        account = accounts.byId(account.id(), false);
        if (READY.equals(session.state())) {
            return new Session(account.id(), account.version(), READY, session.role(), session.mfa(), session.expires());
        }
        Session updated = advance(account, roles, session.mfa(), session.expires());
        if (READY.equals(updated.state())) successfulLogin(account.id());
        return updated;
    }

    Enrollment enrollment(Session session, byte[] secret) {
        if (!ENROLL.equals(session.state())) throw ApiError.denied();
        Accounts.Account account = valid(session, false);
        if (isLocked(account)) throw loginError();
        String text = credentials.secretText(secret);
        String uri = credentials.uri(account.username(), text);
        return new Enrollment(text, uri, credentials.qr(uri));
    }

    byte[] newSecret() { return credentials.secret(); }

    Identity identity(Session session) {
        Accounts.Account account = valid(session, false);
        boolean complete = READY.equals(session.state());
        return new Identity(complete ? Long.toString(account.id()) : null, complete ? account.username() : null,
                complete ? accounts.usableRoles(account) : List.of(), session.role(), session.state());
    }

    @Transactional
    public Session switchRole(Session session, String role) {
        Accounts.Account account = valid(session, true);
        if (!READY.equals(session.state()) || !accounts.usableRoles(account).contains(role)) throw ApiError.denied();
        accounts.audit(account.id(), "ROLE_SWITCH", "ROLE", role, true, null);
        return new Session(account.id(), account.version(), READY, role, session.mfa(), session.expires());
    }

    Accounts.Account valid(Session session, boolean lock) {
        if (session == null || !Instant.now().isBefore(session.expires())) throw ApiError.auth();
        var account = accounts.byId(session.id(), lock);
        if (account == null || !"ACTIVE".equals(account.status()) || account.version() != session.version()) throw ApiError.auth();
        var roles = accounts.usableRoles(account);
        if (roles.isEmpty() || READY.equals(session.state()) && (!roles.contains(session.role())
                || roles.contains("ADMIN") && !session.mfa())) throw ApiError.auth();
        return account;
    }

    void require(Session session, String role, boolean lock) {
        valid(session, lock);
        if (!READY.equals(session.state()) || !role.equals(session.role())) throw ApiError.denied();
    }

    private Session advance(Accounts.Account account, List<String> roles, boolean mfa, Instant deadline) {
        boolean admin = roles.contains("ADMIN");
        String state = admin && account.totpEnabled() && !mfa ? VERIFY
                : account.change() ? PASSWORD : admin && !account.totpEnabled() ? ENROLL : READY;
        boolean ready = READY.equals(state);
        return new Session(account.id(), account.version(), state, ready ? roles.get(0) : null, mfa,
                ready ? Instant.now().plus(Duration.ofHours(8)) : deadline);
    }

    private boolean isLocked(Accounts.Account account) {
        return account.lockedUntil() != null && account.lockedUntil().isAfter(Instant.now());
    }

    private void attemptFailed(Accounts.Account account, String action, boolean locked) {
        if (account != null && "ACTIVE".equals(account.status()) && !locked) {
            int failures = account.lockedUntil() == null ? account.failures() + 1 : 1;
            accounts.update("""
                    UPDATE sys_account SET failed_login_count=?,
                    locked_until=IF(? >= 5, UTC_TIMESTAMP(6) + INTERVAL 15 MINUTE, NULL)
                    WHERE account_id=?
                    """, failures, failures, account.id());
        }
        accounts.audit(account == null ? null : account.id(), action, "ACCOUNT", null, false, "AUTH_FAILED");
    }

    private ApiError loginError() {
        return new ApiError(401, "AUTH_INVALID", "账号或凭据无效，或登录暂时受限。");
    }

    private void successfulLogin(long id) {
        accounts.update("""
                UPDATE sys_account SET failed_login_count=0,locked_until=NULL,last_login_at=UTC_TIMESTAMP(6)
                WHERE account_id=?
                """, id);
        accounts.audit(id, "LOGIN", "ACCOUNT", Long.toString(id), true, null);
    }
}
