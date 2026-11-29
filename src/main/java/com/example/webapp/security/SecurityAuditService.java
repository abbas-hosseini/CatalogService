package com.example.webapp.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Persists security-relevant events to the audit table.
 *
 * <p>Audit logging is best-effort: any persistence failure is logged to the application
 * log and swallowed so that a database problem can never break authentication,
 * authorization, or an administrative action.</p>
 */
@Service
public class SecurityAuditService {
    private static final Logger log = LoggerFactory.getLogger(SecurityAuditService.class);

    private final JdbcTemplate jdbc;

    public SecurityAuditService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Records a login attempt. {@code username} may be null when the request had none. */
    public void login(String username, boolean success, String sourceIp) {
        record(success ? "LOGIN_SUCCESS" : "LOGIN_FAILED", null, null, username, success, sourceIp,
                success ? null : "invalid credentials or disabled account");
    }

    public void logout(UserPrincipal user, String sourceIp) {
        record("LOGOUT", user, user.username(), null, true, sourceIp, null);
    }

    public void passwordChanged(UserPrincipal user, String sourceIp) {
        record("PASSWORD_CHANGE", user, user.username(), null, true, sourceIp, null);
    }

    /** Records an administrative mutation (user/role create, update, delete). */
    public void adminAction(UserPrincipal user, String action, String target, String sourceIp) {
        record("ADMIN_" + action, user, user.username(), target, true, sourceIp, null);
    }

    /** Records a request that was rejected by the authorization layer. */
    public void accessDenied(UserPrincipal user, String path, String sourceIp) {
        record("ACCESS_DENIED", user, user == null ? null : user.username(), path, false, sourceIp, null);
    }

    private void record(String eventType, UserPrincipal user, String username, String target,
                        boolean success, String sourceIp, String detail) {
        try {
            jdbc.update("""
                    INSERT INTO app_security_audit
                        (event_type, actor_user_id, actor_username, target, success, source_ip, detail)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    """,
                    truncate(eventType, 40),
                    user == null ? null : user.id(),
                    truncate(username, 64),
                    truncate(target, 120),
                    success,
                    truncate(sourceIp, 64),
                    truncate(detail, 500));
        } catch (RuntimeException exception) {
            // Never let audit persistence fail the surrounding operation.
            log.warn("Failed to write security audit event {}: {}", eventType, exception.toString());
        }
    }

    private static String truncate(String value, int max) {
        if (value == null) return null;
        return value.length() <= max ? value : value.substring(0, max);
    }
}
