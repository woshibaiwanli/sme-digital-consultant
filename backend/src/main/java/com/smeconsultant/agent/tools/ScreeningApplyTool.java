package com.smeconsultant.agent.tools;

import com.smeconsultant.agent.AgentTool;
import com.smeconsultant.agent.ToolContext;
import com.smeconsultant.agent.ToolSupport;
import com.smeconsultant.common.BizException;
import com.smeconsultant.common.ErrorCodes;
import com.smeconsultant.common.Json;
import com.smeconsultant.repo.CoreRepo;
import com.smeconsultant.repo.Rows.EnterpriseRow;
import com.smeconsultant.repo.Rows.EpRow;
import com.smeconsultant.workflow.ScreeningService;
import com.smeconsultant.workflow.StatusService;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 工具：screening_apply —— 保存初筛字段与初筛结论（人工确认/修正后调用）。
 * 未提供的字段沿用已识别结果与当前库内值（COALESCE），不会丢数据；
 * 初筛结论为空时拒绝保存（需向用户确认“约深度访谈 / 暂不跟进”）。
 */
@Component
public class ScreeningApplyTool implements AgentTool {

    private static final Map<String, String> ALIASES = Map.ofEntries(
            Map.entry("企业名称", "name"), Map.entry("注册地址", "address"), Map.entry("员工人数", "employees"),
            Map.entry("年产值区间", "yearOutput"), Map.entry("行业类型", "industry"), Map.entry("调研日期", "surveyDate"),
            Map.entry("客户联系人", "contact"), Map.entry("数字化阶段", "digitalStage"), Map.entry("改造意愿度", "willingness"),
            Map.entry("现有数字化系统", "systems"), Map.entry("数字化系统", "systems"), Map.entry("优先级", "priority"),
            Map.entry("初筛结论", "conclusion"), Map.entry("备注", "remark"), Map.entry("数字化基础简述", "digitalBase"));

    private final ScreeningService screening;
    private final CoreRepo core;
    private final StatusService status;

    public ScreeningApplyTool(ScreeningService screening, CoreRepo core, StatusService status) {
        this.screening = screening;
        this.core = core;
        this.status = status;
    }

    @Override
    public String name() {
        return "screening_apply";
    }

    @Override
    public String description() {
        return "保存企业-项目（epId）的初筛字段与初筛结论（人工确认/修正后调用）。可传 fields 对象或直接平铺字段；支持字段：name/address/employees/yearOutput/industry/surveyDate(YYYY-MM-DD)/contact/digitalStage/willingness/systems/priority/conclusion/remark。conclusion 必须是“约深度访谈”或“暂不跟进”。未传的字段沿用已有值。";
    }

    @Override
    public String argsSpec() {
        return "{\"epId\":1,\"conclusion\":\"约深度访谈|暂不跟进\",\"fields\":{\"name\":\"企业名称\",\"address\":\"注册地址\",\"employees\":\"86 人\",\"yearOutput\":\"2000万-5000万\",\"industry\":\"装备制造\",\"surveyDate\":\"2027-01-12\",\"contact\":\"联系人 手机号\",\"digitalStage\":\"单点系统（孤岛）\",\"willingness\":\"高（主动想做）\",\"systems\":\"无系统\",\"priority\":\"A 优先跟进\"}}";
    }

    @Override
    public String execute(Map<String, Object> args, ToolContext ctx) {
        long epId = ToolSupport.reqLong(args, "epId", "企业-项目编号");
        EpRow ep;
        EnterpriseRow ent;
        try {
            ep = core.getEp(epId).orElseThrow();
            ent = core.getEnterprise(ep.enterpriseId()).orElse(null);
        } catch (Exception e) {
            return "ERROR: 企业项目不存在（epId=" + epId + "）";
        }

        // 1) 基底：已识别的初筛字段（若有）→ 库内当前值
        Map<String, Object> merged = new LinkedHashMap<>();
        Map<String, Object> extracted = screening.latestExtract(epId);
        if (extracted.get("fields") instanceof Map<?, ?> ef) {
            ef.forEach((k, v) -> merged.put(String.valueOf(k), v));
        }
        if (ent != null) {
            putIfNotNull(merged, "name", ent.name());
            putIfNotNull(merged, "address", ent.address());
            putIfNotNull(merged, "employees", ent.employeeCount());
            putIfNotNull(merged, "yearOutput", ent.annualOutput());
            putIfNotNull(merged, "industry", ent.industry());
            if (ent.contactName() != null) {
                merged.put("contact", ent.contactName() + (ent.contactPhone() == null ? "" : " " + ent.contactPhone()));
            }
        }
        putIfNotNull(merged, "surveyDate", ep.surveyDate());
        putIfNotNull(merged, "digitalStage", ep.digitalStage());
        putIfNotNull(merged, "willingness", ep.willingness());
        putIfNotNull(merged, "priority", ep.priority());
        putIfNotNull(merged, "systems", ep.existingSystem());
        // 只有库里确实有结论时才回填；否则保持为空，由下方“缺少初筛结论”兜底（不能把“未填写”当归一值）
        if ("INTERVIEW".equals(ep.screeningConclusion())) {
            merged.put("conclusion", "约深度访谈");
        } else if ("PASS_ON".equals(ep.screeningConclusion())) {
            merged.put("conclusion", "暂不跟进");
        }

        // 2) 叠加本次入参（fields 对象 + 平铺参数；支持中文键名）
        Map<String, Object> fields = ToolSupport.mapArg(args, "fields");
        Map<String, Object> incoming = new LinkedHashMap<>();
        if (fields != null) {
            fields.forEach((k, v) -> {
                if (v != null) incoming.put(normalizeKey(k), String.valueOf(v).trim());
            });
        }
        args.forEach((k, v) -> {
            if (List.of("epId", "fields").contains(k) || v == null) return;
            String nk = normalizeKey(k);
            if (!"epId".equals(nk) && !"fields".equals(nk)) {
                incoming.put(nk, String.valueOf(v).trim());
            }
        });
        incoming.forEach((k, v) -> {
            if (v == null || String.valueOf(v).isBlank()) merged.remove(k);
            else merged.put(k, v);
        });

        String conclusion = merged.get("conclusion") == null ? "" : String.valueOf(merged.get("conclusion")).trim();
        if (conclusion.isEmpty()) {
            return "ERROR: 缺少初筛结论（conclusion），请向用户确认是“约深度访谈”还是“暂不跟进”后再保存";
        }
        try {
            screening.applyFields(epId, merged, ctx.userId());
        } catch (BizException e) {
            return "ERROR: " + e.getMessage();
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("saved", true);
        out.put("epId", epId);
        out.put("conclusion", conclusion);
        out.put("status", ToolSupport.statusLabel(status.statusOf(epId)));
        out.put("note", "初筛信息已保存。若结论为“约深度访谈”，可继续用 interview_score 处理评测调研表");
        return Json.write(out);
    }

    private String normalizeKey(String key) {
        if (key == null) return "";
        String k = key.trim();
        return ALIASES.getOrDefault(k, k);
    }

    private void putIfNotNull(Map<String, Object> map, String key, Object value) {
        if (value != null && !String.valueOf(value).isBlank()) {
            map.put(key, value);
        }
    }
}
