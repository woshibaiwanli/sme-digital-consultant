package com.smeconsultant.agent.tools;

import com.smeconsultant.agent.AgentTool;
import com.smeconsultant.agent.ToolContext;
import com.smeconsultant.agent.ToolSupport;
import com.smeconsultant.common.Json;
import com.smeconsultant.repo.CoreRepo;
import com.smeconsultant.repo.Rows.EnterpriseHitRow;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 工具：enterprise_lookup —— 按企业名称/信用代码查询企业-项目进度；不传关键词时列出最近的项目。
 * 所有企业在平台上都以“企业-项目”（epId）为操作对象。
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
        return "查询企业-项目列表与当前进度（待初筛/待诊断/待出方案/待出申报书/已出申报书）、初筛结论、诊断等级。可按企业名称或统一社会信用代码模糊查询；不传关键词时返回最近 10 个项目。";
    }

    @Override
    public String argsSpec() {
        return "{\"name\":\"企业名称关键词（可选）\",\"creditCode\":\"统一社会信用代码（可选），都不传=列出最近项目\"}";
    }

    @Override
    public String execute(Map<String, Object> args, ToolContext ctx) {
        String name = ToolSupport.strOr(args, "name", "");
        String code = ToolSupport.strOr(args, "creditCode", "");
        String kw = !code.isEmpty() ? code : name;
        List<EnterpriseHitRow> rows = core.searchEnterprises(kw, 10);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("keyword", kw.isEmpty() ? "(全部)" : kw);
        if (rows.isEmpty()) {
            out.put("found", 0);
            out.put("note", "未找到匹配的企业-项目；如尚未创建，可调用 enterprise_create 新建。");
            return Json.write(out);
        }
        List<Map<String, Object>> items = new ArrayList<>();
        for (EnterpriseHitRow r : rows) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("epId", r.epId());
            m.put("enterpriseName", r.enterpriseName());
            m.put("creditCode", r.creditCode());
            m.put("industry", r.industry());
            m.put("policyProject", r.policyName());
            m.put("status", ToolSupport.statusLabel(r.status()));
            m.put("screeningConclusion", ToolSupport.conclusionLabel(r.screeningConclusion()));
            m.put("surveyDate", r.surveyDate() == null ? null : r.surveyDate().toString());
            m.put("diagnosisLevel", r.diagnosisLevel() == null ? "无等级" : r.diagnosisLevel());
            m.put("existingSystem", r.existingSystem());
            items.add(m);
        }
        out.put("found", items.size());
        out.put("items", items);
        return Json.write(out);
    }
}
