package com.project.backend_api.ax;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.server.ResponseStatusException;

@Component
@ConditionalOnProperty(name = "app.ax.enabled", havingValue = "true")
class AxAccess {
    private final JdbcTemplate jdbc;

    AxAccess(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    Actor requireAdmin() {
        Actor actor = currentRequestActor();
        if (actor == null || !actor.admin()) {
            throw denied();
        }
        return actor;
    }

    Actor currentRequestActor() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth.getAuthorities().stream()
                .noneMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority()))) {
            throw denied();
        }
        var actors = jdbc.query("SELECT id, role, session_epoch FROM users WHERE email = ? FOR SHARE",
                (rs, row) -> new Actor(rs.getLong(1), rs.getString(2), rs.getInt(3)), auth.getName());
        return actors.isEmpty() ? null : actors.getFirst();
    }

    Actor current(long id, boolean lock) {
        var actors = jdbc.query("SELECT id, role, session_epoch FROM users WHERE id = ?" + (lock ? " FOR SHARE" : ""),
                (rs, row) -> new Actor(rs.getLong(1), rs.getString(2), rs.getInt(3)), id);
        return actors.isEmpty() ? null : actors.getFirst();
    }

    static boolean matches(Actor actor, int epoch) {
        return actor != null && actor.admin() && actor.epoch() == epoch;
    }

    static ResponseStatusException denied() {
        return new ResponseStatusException(HttpStatus.FORBIDDEN, "AX_ACCESS_DENIED");
    }

    record Actor(long id, String role, int epoch) {
        boolean admin() { return "ROLE_ADMIN".equals(role); }
    }
}
