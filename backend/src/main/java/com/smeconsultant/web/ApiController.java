package com.smeconsultant.web;

import com.smeconsultant.repo.CoreRepo;
import com.smeconsultant.service.DashboardService;
import com.smeconsultant.service.DetailService;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
public class ApiController {

    private final CoreRepo core;
    private final DetailService detail;
    private final DashboardService dashboard;
    private final JdbcClient jdbc;

    public ApiController(CoreRepo core, DetailService detail, DashboardService dashboard,
                         JdbcClient jdbc) {
        this.core = core;
        this.detail = detail;
        this.dashboard = dashboard;
        this.jdbc = jdbc;
    }

    // ---- 健康检查（DEC-9：healthz 仅进程；readyz 含 MySQL；AI 不可用不影响两者） ----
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
            throw new com.smeconsultant.common.BizException(
                    com.smeconsultant.common.ErrorCodes.AUTH_NO_PERMISSION,
                    "仅管理员或项目经理可创建政策项目");
        }
        long id = core.insertPolicy(body.code(), body.name(),
                body.type() == null ? "数转" : body.type(), body.region(),
                body.startDate(), body.endDate(), body.description(), user.id());
        return Map.of("id", id);
    }

    // ---- 我的企业（企业-项目） ----
    @GetMapping("/api/enterprise-projects")
    public Map<String, Object> listEps(@RequestParam(required = false) String status,
                                       @RequestParam(required = false) String policyType,
                                       @RequestParam(required = false) String q,
                                       @RequestParam(defaultValue = "0") int page,
                                       @RequestParam(defaultValue = "20") int size) {
        return detail.list(status, policyType, q, page, size);
    }

    public record EpCreateBody(String enterpriseName, Long enterpriseId, Long policyProjectId) {}

    @PostMapping("/api/enterprise-projects")
    public Map<String, Object> createEp(@RequestBody EpCreateBody body, Authentication auth) {
        var user = core.findUser(auth.getName()).orElseThrow();
        long entId;
        if (body.enterpriseId() != null) {
            entId = body.enterpriseId();
        } else {
            if (body.enterpriseName() == null || body.enterpriseName().isBlank()) {
                throw new com.smeconsultant.common.BizException(
                        com.smeconsultant.common.ErrorCodes.INTERNAL_ERROR, "企业名称不能为空");
            }
            entId = core.findEnterpriseByName(body.enterpriseName().trim())
                    .orElseGet(() -> core.insertEnterprise(body.enterpriseName().trim(), null, null, user.id()));
        }
        long id = core.insertEp(entId, body.policyProjectId(), null, user.id());
        return Map.of("id", id);
    }

    @GetMapping("/api/enterprise-projects/{id}")
    public Map<String, Object> epDetail(@org.springframework.web.bind.annotation.PathVariable long id) {
        return detail.detail(id);
    }

    // ---- 用户管理（管理员） ----
    @GetMapping("/api/users")
    @PreAuthorize("hasRole('ADMIN')")
    public List<Map<String, Object>> users() {
        return core.listUsers();
    }

    // ---- 看板 ----
    @GetMapping("/api/dashboard/funnel")
    public Map<String, Object> funnel(@RequestParam(required = false) String start,
                                      @RequestParam(required = false) String end,
                                      @RequestParam(required = false) String type,
                                      @RequestParam(required = false) List<String> regions) {
        return dashboard.funnel(start, end, type, regions);
    }

    @GetMapping("/api/dashboard/levels")
    public Map<String, Object> levels(@RequestParam(required = false) String start,
                                      @RequestParam(required = false) String end,
                                      @RequestParam(required = false) String type,
                                      @RequestParam(required = false) List<String> regions) {
        return dashboard.levels(start, end, type, regions);
    }

    @GetMapping("/api/dashboard/trend")
    public Map<String, Object> trend(@RequestParam(required = false) String start,
                                     @RequestParam(required = false) String end,
                                     @RequestParam(required = false) String type,
                                     @RequestParam(required = false) List<String> regions) {
        return dashboard.trend(start, end, type, regions);
    }

    @GetMapping("/api/dashboard/cycle")
    public Map<String, Object> cycle(@RequestParam(required = false) String start,
                                     @RequestParam(required = false) String end,
                                     @RequestParam(required = false) String type,
                                     @RequestParam(required = false) List<String> regions) {
        return dashboard.cycle(start, end, type, regions);
    }
}
