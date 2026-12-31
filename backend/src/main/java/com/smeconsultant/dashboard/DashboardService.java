package com.smeconsultant.dashboard;

import com.smeconsultant.common.BizException;
import com.smeconsultant.common.ErrorCodes;
import com.smeconsultant.repo.DashboardRepo;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 看板口径（与 docs/01-看板口径说明.md 一致）：
 * 漏斗留存率分母 = “约深度访谈”（用户已拍板，参数化在口径文档）；
 * 周期天数 = 完成日 − 调研日期 + 1；区间左开右闭。
 */
@Service
public class DashboardService {

    private final DashboardRepo repo;

    public DashboardService(DashboardRepo repo) {
        this.repo = repo;
    }

    private record Range(LocalDate start, LocalDate end, String type, List<String> regions) {}

    private Range range(String start, String end, String type, List<String> regions) {
        LocalDate s;
        LocalDate e;
        try {
            s = (start == null || start.isBlank()) ? LocalDate.of(LocalDate.now().getYear(), 1, 1)
                    : LocalDate.parse(start);
            e = (end == null || end.isBlank()) ? LocalDate.now() : LocalDate.parse(end);
        } catch (Exception ex) {
            throw new BizException(ErrorCodes.DATE_RANGE_EXCEEDED, "日期格式不正确，应为 yyyy-MM-dd");
        }
        if (s.isAfter(e)) {
            throw new BizException(ErrorCodes.DATE_RANGE_EXCEEDED, "开始日期不能晚于结束日期");
        }
        if (ChronoUnit.DAYS.between(s, e) > 366) {
            throw new BizException(ErrorCodes.DATE_RANGE_EXCEEDED, "日期范围不能超过 1 年");
        }
        String t = (type == null || type.isBlank() || "全部".equals(type)) ? null : type;
        return new Range(s, e, t, regions == null || regions.isEmpty() ? null : regions);
    }

    /** 漏斗：返回各层数量与留存率（分母 0 → null，前端显示 “—”）。 */
    public Map<String, Object> funnel(String start, String end, String type, List<String> regions) {
        Range r = range(start, end, type, regions);
        Map<String, Long> c = repo.funnel(r.start(), r.end(), r.type(), r.regions());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("screening", c.get("screening"));
        out.put("interviewGate", c.get("interviewGate"));
        out.put("interview", c.get("interview"));
        out.put("solution", c.get("solution"));
        out.put("declaration", c.get("declaration"));
        // 留存率：深度访谈层分母=约深度访谈（口径决策）；其余层按上一层
        out.put("retentionInterview", ratio(c.get("interview"), c.get("interviewGate")));
        out.put("retentionSolution", ratio(c.get("solution"), c.get("interview")));
        out.put("retentionDeclaration", ratio(c.get("declaration"), c.get("solution")));
        return out;
    }

    private Double ratio(Long num, Long den) {
        if (num == null || den == null || den == 0) {
            return null;
        }
        return Math.round(num * 10000.0 / den) / 100.0;
    }

    /** 等级分布。 */
    public Map<String, Object> levels(String start, String end, String type, List<String> regions) {
        Range r = range(start, end, type, regions);
        return new LinkedHashMap<>(repo.levels(r.start(), r.end(), r.type(), r.regions()));
    }

    /** 跟进趋势：区间 ≤ 1 个月按日，> 1 个月按月。 */
    public Map<String, Object> trend(String start, String end, String type, List<String> regions) {
        Range r = range(start, end, type, regions);
        boolean monthly = ChronoUnit.DAYS.between(r.start(), r.end()) > 31;
        List<DashboardRepo.TrendRow> rows = repo.trendRows(r.start(), r.end(), r.type(), r.regions());
        Map<String, long[]> agg = new LinkedHashMap<>();
        for (DashboardRepo.TrendRow row : rows) {
            if (row.d() == null) continue;
            String key = monthly ? row.d().toString().substring(0, 7) : row.d().toString();
            long[] cur = agg.computeIfAbsent(key, k -> new long[2]);
            cur[0] += row.added();
            cur[1] += row.screened();
        }
        // 补全空档
        List<String> buckets = new ArrayList<>();
        if (!monthly) {
            for (LocalDate d = r.start(); !d.isAfter(r.end()); d = d.plusDays(1)) {
                buckets.add(d.toString());
            }
        } else {
            for (LocalDate d = r.start().withDayOfMonth(1); !d.isAfter(r.end()); d = d.plusMonths(1)) {
                buckets.add(d.toString().substring(0, 7));
            }
        }
        List<Map<String, Object>> series = new ArrayList<>();
        for (String b : buckets) {
            long[] v = agg.getOrDefault(b, new long[2]);
            series.add(Map.of("bucket", b, "added", v[0], "screened", v[1]));
        }
        return Map.of("monthly", monthly, "series", series);
    }

    /** 周期分布：天数 = 完成日 − 调研日期 + 1；桶 (0,7] (7,15] (15,30] (30,60] (60,90] (90,120] (120,∞)。 */
    public Map<String, Object> cycle(String start, String end, String type, List<String> regions) {
        Range r = range(start, end, type, regions);
        List<DashboardRepo.CycleRow> rows = repo.cycleRows(r.start(), r.end(), r.type(), r.regions());
        List<String> labels = List.of("0-7天", "7-15天", "15-30天", "30-60天", "60-90天", "90-120天", ">120天");
        Map<String, Long> buckets = new LinkedHashMap<>();
        labels.forEach(l -> buckets.put(l, 0L));
        long noSurvey = 0;
        for (DashboardRepo.CycleRow row : rows) {
            if (row.surveyDate() == null || row.doneDate() == null) {
                noSurvey++;
                continue;
            }
            long days = ChronoUnit.DAYS.between(row.surveyDate(), row.doneDate()) + 1;
            String label;
            if (days <= 7) label = "0-7天";
            else if (days <= 15) label = "7-15天";
            else if (days <= 30) label = "15-30天";
            else if (days <= 60) label = "30-60天";
            else if (days <= 90) label = "60-90天";
            else if (days <= 120) label = "90-120天";
            else label = ">120天";
            buckets.merge(label, 1L, Long::sum);
        }
        Map<String, Object> out = new LinkedHashMap<>(buckets);
        out.put("skippedNoSurvey", noSurvey);
        return out;
    }
}
