package com.smeconsultant.system;

import com.smeconsultant.common.BizException;
import com.smeconsultant.common.ErrorCodes;
import com.smeconsultant.repo.CoreRepo;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 系统类接口：健康检查、政策项目、用户管理。
 */
@RestController
public class SystemController {

    private final CoreRepo core;
    private final JdbcClient jdbc;

    public SystemController(CoreRepo core, JdbcClient jdbc) {
        this.core = core;
        this.jdbc = jdbc;
    }

    // ---- 健康检查：healthz 仅进程；readyz 含 MySQL；AI 不可用不影响两者 ----
    @GetMapping("/healthz")
    public Map<String, Object> healthz() {
        return Map.of("status", "UP");
    }

    @GetMapping("/readyz")
    public Map<String, Object> readyz() {
        boolean db = jdbc.sql("SELECT 1").query(Integer.class).optional().isPresent();
        return Map.of("status", db ? "UP" : "DEGRADED", "db", db);
    }

    // ---- 政策项目 ----
    @GetMapping("/api/policy-projects")
    public List<?> policies() {
        return core.listPolicies();
    }

    public record PolicyBody(String code, String name, String type, String region,
                             LocalDate startDate, LocalDate endDate, String description) {}

    @PostMapping("/api/policy-projects")
    public Map<String, Object> createPolicy(@RequestBody PolicyBody body, Authentication auth) {
        var user = core.findUser(auth.getName()).orElseThrow();
        if (!"ADMIN".equals(user.role()) && !"PROJECT_MANAGER".equals(user.role())) {
            throw new BizException(ErrorCodes.AUTH_NO_PERMISSION, "仅管理员或项目经理可创建政策项目");
        }
        long id = core.insertPolicy(body.code(), body.name(),
                body.type() == null ? "数转" : body.type(), body.region(),
                body.startDate(), body.endDate(), body.description(), user.id());
        return Map.of("id", id);
    }

    // ---- 用户管理（管理员） ----
    @GetMapping("/api/users")
    @PreAuthorize("hasRole('ADMIN')")
    public List<Map<String, Object>> users() {
        return core.listUsers();
    }
}
