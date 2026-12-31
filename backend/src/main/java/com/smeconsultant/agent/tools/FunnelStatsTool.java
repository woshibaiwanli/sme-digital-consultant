package com.smeconsultant.agent.tools;

import com.smeconsultant.agent.AgentTool;
import com.smeconsultant.agent.ToolContext;
import com.smeconsultant.common.BizException;
import com.smeconsultant.common.Json;
import com.smeconsultant.dashboard.DashboardService;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 工具：funnel_stats —— 查询数据看板的漏斗/等级分布（与看板页面同一套口径与查询）。
 */
@Component
public class FunnelStatsTool implements AgentTool {

    private final DashboardService dashboard;

    public FunnelStatsTool(DashboardService dashboard) {
        this.dashboard = dashboard;
    }

    @Override
    public String name() {
        return "funnel_stats";
    }

    @Override
    public String description() {
        return "查询数据看板统计：业务转化漏斗（初筛/约深度访谈/诊断/方案/申报书 数量与留存率）与数字化等级分布。默认当年 1 月 1 日至今、全部项目类型。";
    }

    @Override
    public String argsSpec() {
        return "{\"start\":\"可选 yyyy-MM-dd，默认当年1月1日\",\"end\":\"可选 yyyy-MM-dd，默认今天\",\"type\":\"可选，如 数转；留空为全部\"}";
    }

    @Override
    public String execute(Map<String, Object> args, ToolContext ctx) {
        String start = str(args.get("start"));
        String end = str(args.get("end"));
        String type = str(args.get("type"));
        try {
            Map<String, Object> funnel = dashboard.funnel(start, end, type, null);
            Map<String, Object> levels = dashboard.levels(start, end, type, null);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("funnel", funnel);
            out.put("levels", levels);
            return Json.write(out);
        } catch (BizException e) {
            return "ERROR: " + e.getMessage();
        }
    }

    private String str(Object o) {
        return o == null ? "" : String.valueOf(o).trim();
    }
}
