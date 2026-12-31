package com.smeconsultant.repo;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 看板查询：SQL 只负责过滤与取原始行，聚合/格式化在 Java 完成（跨 MySQL/H2 可移植）。
 * 口径与 docs/01-看板口径说明.md 保持一致。
 */
@Repository
public class DashboardRepo {

    private final NamedParameterJdbcTemplate np;

    public DashboardRepo(NamedParameterJdbcTemplate np) {
        this.np = np;
    }

    private MapSqlParameterSource params(LocalDate start, LocalDate end, String type, List<String> regions) {
        var ps = new MapSqlParameterSource().addValue("start", start).addValue("end", end);
        if (type != null) ps.addValue("ptype", type);
        if (regions != null && !regions.isEmpty()) ps.addValue("regions", regions);
        return ps;
    }

    /** 企业-项目主筛选（调研日期区间 + 项目类型 + 区域）。 */
    private String baseWhere(String type, List<String> regions) {
        StringBuilder sb = new StringBuilder();
        if (type != null) sb.append(" AND p.type = :ptype ");
        if (regions != null && !regions.isEmpty())
            sb.append(" AND (e.province IN (:regions) OR e.city IN (:regions) OR e.district IN (:regions)) ");
        return sb.toString();
    }

    /** 漏斗：L1=进闸总数；L1Gate=其中约深度访谈；L2..L4=各环节存在当前有效文件。 */
    public Map<String, Long> funnel(LocalDate start, LocalDate end, String type, List<String> regions) {
        String base = """
                FROM enterprise_project ep
                JOIN enterprise e ON e.id = ep.enterprise_id
                JOIN policy_project p ON p.id = ep.policy_project_id
                WHERE ep.survey_date BETWEEN :start AND :end
                """ + baseWhere(type, regions);
        var ps = params(start, end, type, regions);
        Map<String, Long> m = new HashMap<>();
        m.put("screening", count("SELECT COUNT(*) " + base, ps));
        m.put("interviewGate", count("SELECT COUNT(*) " + base + " AND ep.screening_conclusion = 'INTERVIEW'", ps));
        m.put("interview", count("SELECT COUNT(*) " + base + layer("interview", "report"), ps));
        m.put("solution", count("SELECT COUNT(*) " + base + layer("solution", null), ps));
        m.put("declaration", count("SELECT COUNT(*) " + base + layer("declaration", null), ps));
        return m;
    }

    private String layer(String stage, String kind) {
        String kindCond = kind != null ? " AND c.kind = '" + kind + "'" : "";
        return """
                 AND EXISTS (SELECT 1 FROM v_current_stage_file c
                             WHERE c.enterprise_project_id = ep.id AND c.stage = '%s'%s)
                """.formatted(stage, kindCond);
    }

    /** 等级分布。 */
    public Map<String, Long> levels(LocalDate start, LocalDate end, String type, List<String> regions) {
        String base = """
                FROM enterprise_project ep
                JOIN enterprise e ON e.id = ep.enterprise_id
                JOIN policy_project p ON p.id = ep.policy_project_id
                WHERE ep.survey_date BETWEEN :start AND :end
                """ + baseWhere(type, regions);
        var ps = params(start, end, type, regions);
        long total = count("SELECT COUNT(*) " + base, ps);
        Map<String, Long> m = new HashMap<>();
        long withLevel = 0;
        for (String lv : List.of("一级", "二级", "三级", "四级")) {
            long n = count("SELECT COUNT(*) " + base + " AND ep.diagnosis_level = :lv",
                    params(start, end, type, regions).addValue("lv", lv));
            m.put(lv, n);
            withLevel += n;
        }
        m.put("total", total);
        m.put("none", Math.max(0, total - withLevel));
        return m;
    }

    /** 趋势原始行：d = 日期, added = 新增企业-项目, screened = 初筛表提交。 */
    public record TrendRow(LocalDate d, int added, int screened) {}

    public List<TrendRow> trendRows(LocalDate start, LocalDate end, String type, List<String> regions) {
        String filter = baseWhere(type, regions);
        String sql = """
                SELECT ep.created_at AS d, 1 AS added, 0 AS screened
                FROM enterprise_project ep
                JOIN enterprise e ON e.id = ep.enterprise_id
                JOIN policy_project p ON p.id = ep.policy_project_id
                WHERE CAST(ep.created_at AS DATE) BETWEEN :start AND :end
                """ + filter + """
                UNION ALL
                SELECT CAST(c.effective_at AS DATE) AS d, 0 AS added, 1 AS screened
                FROM v_current_stage_file c
                JOIN enterprise_project ep ON ep.id = c.enterprise_project_id
                JOIN enterprise e ON e.id = ep.enterprise_id
                JOIN policy_project p ON p.id = ep.policy_project_id
                WHERE c.stage = 'screening' AND c.kind = 'form'
                  AND CAST(c.effective_at AS DATE) BETWEEN :start AND :end
                """ + filter;
        return np.query(sql, params(start, end, type, regions),
                (rs, i) -> new TrendRow(
                        rs.getDate("d") == null ? null : rs.getDate("d").toLocalDate(),
                        rs.getInt("added"), rs.getInt("screened")));
    }

    /** 周期原始行：调研日期 → 申报书当前有效版本日期（多 kind 取 MAX）。 */
    public record CycleRow(LocalDate surveyDate, LocalDate doneDate) {}

    public List<CycleRow> cycleRows(LocalDate start, LocalDate end, String type, List<String> regions) {
        String sql = """
                SELECT ep.survey_date AS surveyDate, MAX(CAST(c.effective_at AS DATE)) AS doneDate
                FROM enterprise_project ep
                JOIN enterprise e ON e.id = ep.enterprise_id
                JOIN policy_project p ON p.id = ep.policy_project_id
                JOIN v_current_stage_file c ON c.enterprise_project_id = ep.id AND c.stage = 'declaration'
                WHERE ep.survey_date BETWEEN :start AND :end
                """ + baseWhere(type, regions) + """
                GROUP BY ep.id, ep.survey_date
                """;
        return np.query(sql, params(start, end, type, regions),
                (rs, i) -> new CycleRow(
                        rs.getDate("surveyDate") == null ? null : rs.getDate("surveyDate").toLocalDate(),
                        rs.getDate("doneDate") == null ? null : rs.getDate("doneDate").toLocalDate()));
    }

    private long count(String sql, MapSqlParameterSource ps) {
        Long n = np.queryForObject(sql, ps, Long.class);
        return n == null ? 0 : n;
    }
}
