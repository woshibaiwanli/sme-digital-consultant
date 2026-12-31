package com.smeconsultant.agent.tools;

import com.smeconsultant.agent.AgentTool;
import com.smeconsultant.agent.ToolContext;
import com.smeconsultant.agent.ToolSupport;
import com.smeconsultant.common.BizException;
import com.smeconsultant.common.ErrorCodes;
import com.smeconsultant.common.Json;
import com.smeconsultant.repo.Rows.EnterpriseRow;
import com.smeconsultant.repo.Rows.FileItem;
import com.smeconsultant.repo.Rows.PolicyRow;
import com.smeconsultant.workflow.DetailService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 工具：enterprise_detail —— 查看单个企业-项目的完整情况：
 * 企业信息、进度、初筛结论/抽取结果、评测得分、各环节文件（fileId 可删除/下载）。
 */
@Component
public class EnterpriseDetailTool implements AgentTool {

    private final DetailService detail;

    public EnterpriseDetailTool(DetailService detail) {
        this.detail = detail;
    }

    @Override
    public String name() {
        return "enterprise_detail";
    }

    @Override
    public String description() {
        return "查询指定企业-项目（epId）的完整详情：企业信息、当前进度、初筛结论、初筛抽取字段与错误、最新评测得分/等级、各环节文件清单（含 fileId、是否当前有效版本、是否文件缺失）。执行下一步操作前用它确认状态与文件。";
    }

    @Override
    public String argsSpec() {
        return "{\"epId\":\"企业-项目编号（来自 enterprise_lookup / enterprise_create）\"}";
    }

    @Override
    @SuppressWarnings("unchecked")
    public String execute(Map<String, Object> args, ToolContext ctx) {
        long epId = ToolSupport.reqLong(args, "epId", "企业-项目编号");
        Map<String, Object> d;
        try {
            d = detail.detail(epId);
        } catch (BizException e) {
            return "ERROR: " + e.getMessage();
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("epId", d.get("id"));
        out.put("status", ToolSupport.statusLabel(String.valueOf(d.get("status"))));
        out.put("statusCode", d.get("status"));

        EnterpriseRow ent = (EnterpriseRow) d.get("enterprise");
        if (ent != null) {
            Map<String, Object> e = new LinkedHashMap<>();
            e.put("name", ent.name());
            e.put("creditCode", ent.creditCode());
            e.put("industry", ent.industry());
            e.put("address", ent.address());
            e.put("employeeCount", ent.employeeCount());
            e.put("annualOutput", ent.annualOutput());
            e.put("contactName", ent.contactName());
            e.put("contactPhone", ent.contactPhone());
            out.put("enterprise", e);
        }
        PolicyRow pol = (PolicyRow) d.get("policy");
        if (pol != null) {
            out.put("policyProject", pol.name());
        }
        out.put("surveyDate", str(d.get("surveyDate")));
        out.put("digitalStage", str(d.get("digitalStage")));
        out.put("willingness", str(d.get("willingness")));
        out.put("priority", str(d.get("priority")));
        out.put("existingSystem", str(d.get("existingSystem")));
        out.put("screeningConclusion", ToolSupport.conclusionLabel(str(d.get("conclusion"))));
        out.put("diagnosisLevel", d.get("diagnosisLevel") == null ? null : d.get("diagnosisLevel"));

        // 评测得分
        Object survey = d.get("latestSurvey");
        if (survey instanceof Map<?, ?> sm) {
            Map<String, Object> s = new LinkedHashMap<>();
            s.put("totalScore", sm.get("totalScore"));
            s.put("level", sm.get("level"));
            s.put("ruleVersion", sm.get("ruleVersion"));
            Object detailObj = sm.get("detail");
            if (detailObj instanceof Map<?, ?> dm && dm.get("dims") instanceof List<?> dims) {
                List<Map<String, Object>> dimList = new ArrayList<>();
                for (Object o : dims) {
                    if (o instanceof Map<?, ?> dim) {
                        Map<String, Object> m = new LinkedHashMap<>();
                        m.put("code", dim.get("code"));
                        m.put("name", dim.get("name"));
                        m.put("score", dim.get("score"));
                        m.put("fullScore", dim.get("fullScore"));
                        dimList.add(m);
                    }
                }
                s.put("dims", dimList);
            }
            out.put("survey", s);
        }

        // 各环节文件
        List<Map<String, Object>> files = new ArrayList<>();
        Object stagesObj = d.get("stages");
        if (stagesObj instanceof Map<?, ?> stages) {
            for (String stage : List.of("screening", "interview", "solution", "declaration")) {
                Object listObj = stages.get(stage);
                if (!(listObj instanceof List<?> list)) continue;
                for (Object o : list) {
                    FileItem f = (FileItem) o;
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("fileId", f.id());
                    m.put("stage", f.stage());
                    m.put("kind", f.kind());
                    m.put("source", f.source());
                    m.put("name", f.fileName());
                    m.put("sizeBytes", f.sizeBytes());
                    m.put("current", f.current());
                    m.put("effectiveAt", f.effectiveAt() == null ? null : f.effectiveAt().toString());
                    if (f.missingReason() != null) {
                        m.put("fileMissing", true);
                    }
                    files.add(m);
                }
            }
        }
        out.put("files", files);

        // 最新初筛抽取结果
        Object extract = d.get("screeningExtract");
        if (extract instanceof Map<?, ?> em && !em.isEmpty()) {
            Map<String, Object> ex = new LinkedHashMap<>();
            ex.put("fields", em.get("fields"));
            ex.put("errors", em.get("errors"));
            out.put("screeningExtract", ex);
        }
        return Json.write(out);
    }

    private String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }
}
