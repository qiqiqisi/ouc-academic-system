package com.ouc.academic;

import java.time.Instant;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

@Repository
class Accounts {
    record Account(long id, String username, String hash, String status, String kind, long version, boolean change,
                   byte[] encryptedSecret, boolean totpEnabled, Long lastStep, int failures, Instant lockedUntil) {}

    private final JdbcTemplate db;
    Accounts(JdbcTemplate db) { this.db = db; }

    int update(String sql, Object... values) { return db.update(sql, values); }

    Account byUsername(String username) {
        return find("username = ? FOR UPDATE", username);
    }
    Account byId(long id, boolean lock) {
        return find("account_id = ?" + (lock ? " FOR UPDATE" : ""), id);
    }
    private Account find(String predicate, Object argument) {
        return db.query("SELECT * FROM sys_account WHERE " + predicate, (rs, row) -> {
            var lockedUntil = rs.getTimestamp("locked_until");
            return new Account(rs.getLong("account_id"), rs.getString("username"), rs.getString("password_hash"),
                    rs.getString("status"), rs.getString("profile_kind"), rs.getLong("auth_version"),
                    rs.getBoolean("must_change_password"), rs.getBytes("totp_secret_encrypted"),
                    rs.getBoolean("totp_enabled"), rs.getObject("totp_last_used_step", Long.class),
                    rs.getInt("failed_login_count"), lockedUntil == null ? null : lockedUntil.toInstant());
        }, argument).stream().findFirst().orElse(null);
    }
    List<String> roles(long id) {
        return db.queryForList("""
                SELECT r.role_code FROM sys_account_role ar JOIN sys_role r USING(role_id)
                WHERE ar.account_id = ? ORDER BY r.role_id
                """, String.class, id);
    }
    List<String> usableRoles(Account account) {
        List<String> roles = roles(account.id());
        if ("NONE".equals(account.kind())) return roles.contains("ADMIN") ? List.of("ADMIN") : List.of();
        boolean present = switch (account.kind()) {
            case "STUDENT" -> exists("SELECT COUNT(*) FROM student WHERE account_id=?", account.id());
            case "TEACHER" -> exists("SELECT COUNT(*) FROM teacher WHERE account_id=?", account.id());
            default -> false;
        };
        return roles.stream().filter(role -> "ADMIN".equals(role) || present && role.equals(account.kind())).toList();
    }
    boolean exists(String sql, Object... parameters) {
        return db.queryForObject(sql, Long.class, parameters) > 0;
    }
    void lockAnchor() {
        db.queryForObject("SELECT role_id FROM sys_role WHERE role_code='ADMIN' FOR UPDATE", Long.class);
    }
    boolean anyAdmins(boolean activeOnly) {
        return !db.queryForList("""
                SELECT a.account_id FROM sys_account_role ar JOIN sys_role r USING(role_id)
                JOIN sys_account a USING(account_id) WHERE r.role_code='ADMIN'
                """ + (activeOnly ? " AND a.status='ACTIVE'" : "") + " LIMIT 1 FOR UPDATE", Long.class).isEmpty();
    }
    long create(String username, String hash) {
        return insert("INSERT INTO sys_account(username,password_hash) VALUES (?,?)", username, hash);
    }
    long insert(String sql, Object... values) {
        var key = new GeneratedKeyHolder();
        db.update(connection -> {
            var statement = connection.prepareStatement(sql, java.sql.Statement.RETURN_GENERATED_KEYS);
            for (int i = 0; i < values.length; i++) statement.setObject(i + 1, values[i]);
            return statement;
        }, key);
        return key.getKey().longValue();
    }
    void addRole(long id, String role) {
        db.update("INSERT INTO sys_account_role SELECT ?,role_id FROM sys_role WHERE role_code=?", id, role);
    }
    void removeRole(long id, String role) {
        db.update("""
                DELETE ar FROM sys_account_role ar JOIN sys_role r USING(role_id)
                WHERE ar.account_id=? AND r.role_code=?
                """, id, role);
    }
    void version(long id) {
        db.update("UPDATE sys_account SET auth_version=auth_version+1 WHERE account_id=?", id);
    }
    void setKind(long id, String kind) {
        db.update("UPDATE sys_account SET profile_kind=?,auth_version=auth_version+1 WHERE account_id=?", kind, id);
    }
    void audit(Long actor, String action, String type, String id, boolean success, String code) {
        db.update("""
                INSERT INTO sys_audit_log(actor_account_id,action,target_type,target_id,outcome,detail_json)
                VALUES(?,?,?,?,?,IF(? IS NULL,NULL,JSON_OBJECT('code',?)))
                """, actor, action, type, id, success ? "SUCCESS" : "FAILURE", code, code);
    }
}
