package com.smeconsultant.agent.tools;

import com.smeconsultant.agent.AgentTool;
import com.smeconsultant.agent.ToolContext;
import com.smeconsultant.agent.ToolSupport;
import com.smeconsultant.common.Json;
import com.smeconsultant.repo.CoreRepo;
import com.smeconsultant.repo.Rows.PolicyRow;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 工具：enterprise_create —— 新建企业-项目（复用同名企业主档；必须关联一个政策项目）。
 */
@Component
public class EnterpriseCreateTool implements AgentTool {

    private final CoreRepo core;

    public EnterpriseCreateTool(CoreRepo core) {
        this.core = core;
    }

    @Override
    public String name() {
        return "enterprise_create";
    }

    @Override
    public String description() {
        return "为一家企业创建一个政策项目跟进记录（企业-项目，初始进度“待初筛”）。企业同名时复用已有企业主档。需要指定政策项目：policyProjectId、policyName 或 policyCode 之一；若平台还没有政策项目，需先调用 policy_create。";
    }

    @Override
    public String argsSpec() {
        return "{\"enterpriseName\":\"企业名称（必填）\",\"policyProjectId\":\"政策项目 id（可选）\",\"policyName\":\"或政策名称关键词（可选）\",\"policyCode\":\"或政策编号（可选）\"}";
    }

    @Override
    public String execute(Map<String, Object> args, ToolContext ctx) {
        String entName = ToolSupport.strOr(args, "enterpriseName", "");
        if (entName.isEmpty()) {
            return "ERROR: 缺少必填参数 enterpriseName（企业名称）";
        }
        if (entName.length() > 150) {
            return "ERROR: 企业名称过长（最多 150 字）";
        }
        PolicyRow policy = resolvePolicy(args);
        if (policy == null) {
            return "ERROR: 未指定或未找到政策项目。请先调用 policy_list 查看；若还没有政策项目，请先调用 policy_create 创建后再重试。";
        }
        long entId = core.findEnterpriseByName(entName)
                .orElseGet(() -> core.insertEnterprise(entName, null, null, ctx.userId()));
        long epId = core.insertEp(entId, policy.id(), null, ctx.userId());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("epId", epId);
        out.put("enterpriseId", entId);
        out.put("enterpriseName", entName);
        out.put("policyProjectId", policy.id());
        out.put("policyName", policy.name());
        out.put("status", "待初筛");
        out.put("note", "创建成功。接下来可上传初筛调研表（screening_upload）或直接用 application/json 参数保存初筛信息（screening_apply）");
        return Json.write(out);
    }

    private PolicyRow resolvePolicy(Map<String, Object> args) {
        Long pid = ToolSupport.longOrNull(args, "policyProjectId");
        if (pid != null) {
            return core.findPolicy(pid).orElse(null);
        }
        String code = ToolSupport.strOr(args, "policyCode", "");
        if (!code.isEmpty()) {
            PolicyRow p = core.findPolicyByCode(code).orElse(null);
            if (p != null) return p;
        }
        String name = ToolSupport.strOr(args, "policyName", "");
        if (!name.isEmpty()) {
            PolicyRow p = core.findPolicyByName(name).orElse(null);
            if (p != null) return p;
        }
        // 未明确指定：只有一个政策项目时取它，避免用户多说一句
        List<PolicyRow> all = core.listPolicies();
        if (all.size() == 1) {
            return all.get(0);
        }
        if (all.size() > 1) {
            List<Map<String, Object>> brief = new ArrayList<>();
            for (PolicyRow p : all) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", p.id());
                m.put("code", p.code());
                m.put("name", p.name());
                brief.add(m);
            }
            throw new com.smeconsultant.common.BizException(
                    com.smeconsultant.common.ErrorCodes.PARAM_INVALID,
                    "当前有多个政策项目，请指定 policyProjectId / policyName：" + Json.write(brief));
        }
        return null;
    }
}
