package com.smeconsultant.system;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 健康检查（运维探针，非业务入口）：
 * <ul>
 *   <li>{@code /healthz}：仅进程存活（Docker healthcheck 使用）；</li>
 *   <li>{@code /readyz}：进程 + MySQL 连通；DB 不通返回 503 DEGRADED，但进程不退出；</li>
 *   <li>AI 模型不可用不影响以上两者（AI 只影响对话功能本身）。</li>
 * </ul>
 */
@RestController
public class HealthController {

    private static final Logger log = LoggerFactory.getLogger(HealthController.class);

    private final JdbcClient jdbc;

    public HealthController(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/healthz")
    public Map<String, Object> healthz() {
        return Map.of("status", "UP");
    }

    @GetMapping("/readyz")
    public ResponseEntity<Map<String, Object>> readyz() {
        try {
            jdbc.sql("SELECT 1").query(Integer.class).optional();
            return ResponseEntity.ok(Map.of("status", "UP", "db", true));
        } catch (Exception e) {
            log.warn("readyz database check failed: {}", e.getMessage());
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("status", "DEGRADED", "db", false));
        }
    }
}
