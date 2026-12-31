package com.smeconsultant.agent.tools;

import com.smeconsultant.agent.AgentTool;
import com.smeconsultant.agent.ToolContext;
import com.smeconsultant.common.Json;
import com.smeconsultant.repo.CoreRepo;
import com.smeconsultant.repo.Rows.EnterpriseHitRow;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 工具：enterprise_lookup —— 查询企业-项目的当前进度、初筛结论、诊断等级等（真实数据库 v_ep_status）。
 */
@Component
public class EnterpriseLookupTool implements AgentTool {

    private final CoreRepo core;

    public EnterpriseLookupTool(CoreRepo core) {
        this.core = core;
    }

    @Override
    public String name() {
        return "enterprise_lookup";
    }

    @Override
    public String description() {
        return "按企业名称或统一社会信用代码查询企业-项目的当前进度（待初筛/待诊断/待出方案/待出申报书/已出申报书）、初筛结论、诊断等级、调研日期。回答具体企业情况前先调用它。";
    }

    @Override
    public String argsSpec() {
        return "{\"name\":\"企业名称关键词（可选，模糊匹配）\",\"creditCode\":\"统一社会信用代码（可选）\"}";
    }

    @Override
    public String execute(Map<String, Object> args, ToolContext ctx) {
        String name = str(args.get("name"));
        String code = str(args.get("creditCode"));
        String kw = !code.isEmpty() ? code : name;
        if (kw.isEmpty()) {
            return "ERROR: 请至少提供 name 或 creditCode 参数";
        }
        List<EnterpriseHitRow> rows = core.searchEnterprises(kw, 5);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("keyword", kw);
        if (rows.isEmpty()) {
            out.put("found", 0);
            out.put("note", "未找到匹配的企业-项目记录，请确认企业名称或信用代码");
            return Json.write(out);
        }
        List<Map<String, Object>> items = new ArrayList<>();
        for (EnterpriseHitRow r : rows) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("enterpriseName", r.enterpriseName());
            m.put("creditCode", r.creditCode());
            m.put("industry", r.industry());
            m.put("policyProject", r.policyName());
            m.put("status", statusLabel(r.status()));
            m.put("screeningConclusion", conclusionLabel(r.screeningConclusion()));
            m.put("surveyDate", r.surveyDate() == null ? null : r.surveyDate().toString());
            m.put("diagnosisLevel", r.diagnosisLevel() == null ? "无等级" : r.diagnosisLevel());
            m.put("existingSystem", r.existingSystem());
            items.add(m);
        }
        out.put("found", items.size());
        out.put("items", items);
        return Json.write(out);
    }

    private String statusLabel(String status) {
        if (status == null) return "未知";
        return switch (status) {
            case "TO_SCREENING" -> "待初筛";
            case "TO_INTERVIEW" -> "待诊断";
            case "TO_SOLUTION" -> "待出方案";
            case "TO_DECLARATION" -> "待出申报书";
            case "DECLARED" -> "已出申报书";
            default -> status;
        };
    }

    private String conclusionLabel(String c) {
        if (c == null) return "未填写";
        return switch (c) {
            case "INTERVIEW" -> "约深度访谈";
            case "PASS_ON" -> "暂不跟进";
            default -> c;
        };
    }

    private String str(Object o) {
        return o == null ? "" : String.valueOf(o).trim();
    }
}
