package com.smeconsultant.agent.tools;

import com.smeconsultant.agent.AgentTool;
import com.smeconsultant.agent.ToolContext;
import com.smeconsultant.agent.ToolSupport;
import com.smeconsultant.common.BizException;
import com.smeconsultant.common.ErrorCodes;
import com.smeconsultant.common.Json;
import com.smeconsultant.dashboard.DashboardService;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 工具：dashboard_stats —— 数据看板四张图的数据（漏斗 / 等级分布 / 跟进趋势 / 申报周期），
 * 与看板页面同一套口径与查询（docs/01-看板口径说明.md）。
 */
@Component
public class DashboardStatsTool implements AgentTool {

    private final DashboardService dashboard;

    public DashboardStatsTool(DashboardService dashboard) {
        this.dashboard = dashboard;
    }

    @Override
    public String name() {
        return "dashboard_stats";
    }

    @Override
    public String description() {
        return "查询数据看板统计：业务转化漏斗（含留存率，分母=约深度访谈/上一层）、数字化等级分布、跟进数据趋势、完成申报书周期分布。默认日期为当年 1 月 1 日至今、全部项目类型；日期跨度不能超过 1 年。";
    }

    @Override
    public String argsSpec() {
        return "{\"start\":\"可选 yyyy-MM-dd，默认当年1月1日\",\"end\":\"可选 yyyy-MM-dd，默认今天\",\"type\":\"可选，如 数转；留空为全部\"}";
    }

    @Override
    public String execute(Map<String, Object> args, ToolContext ctx) {
        String start = ToolSupport.strOr(args, "start", "");
        String end = ToolSupport.strOr(args, "end", "");
        String type = ToolSupport.strOr(args, "type", "");
        try {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("funnel", dashboard.funnel(start, end, type, null));
            out.put("levels", dashboard.levels(start, end, type, null));
            out.put("trend", dashboard.trend(start, end, type, null));
            out.put("cycle", dashboard.cycle(start, end, type, null));
            return Json.write(out);
        } catch (BizException e) {
            return "ERROR: " + e.getMessage();
        }
    }
}
