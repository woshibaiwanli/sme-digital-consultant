package com.smeconsultant.llm;

import tools.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Mock LLM：确定性实现，无 Key 也能完整开发/演示/跑 CI。
 * 协议：userPrompt 首行 TASK=<type>，随后为 "键: 值" 行（值已由解析层归一）。
 */
public class MockLlmClient implements LlmClient {

    private static final Logger log = LoggerFactory.getLogger(MockLlmClient.class);
    private static final Pattern LINE = Pattern.compile("^([^:\\n]{1,30})\\s*[:：]\\s*(.+)$");

    private final ObjectMapper om = new ObjectMapper();

    @Override
    public String completeJson(String role, String systemPrompt, String userPrompt) {
        String task = firstLine(userPrompt).replace("TASK=", "").trim();
        Map<String, String> kv = parseLines(userPrompt);
        try {
            return switch (task) {
                case "screening_extract" -> om.writeValueAsString(screeningExtract(kv));
                case "report" -> om.writeValueAsString(reportParagraphs(kv));
                case "declaration" -> om.writeValueAsString(declarationSections(kv));
                case "optimize" -> om.writeValueAsString(optimize(kv));
                case "agent" -> om.writeValueAsString(agent(kv));
                default -> om.writeValueAsString(Map.of("note", "unknown task: " + task));
            };
        } catch (Exception e) {
            log.error("mock llm serialize failed", e);
            throw new IllegalStateException(e);
        }
    }

    private Map<String, Object> screeningExtract(Map<String, String> kv) {
        Map<String, String> f = new LinkedHashMap<>();
        put(f, kv, "企业名称", "name");
        put(f, kv, "注册地址", "address");
        put(f, kv, "员工人数", "employees");
        put(f, kv, "年产值区间", "yearOutput");
        put(f, kv, "行业类型", "industry");
        put(f, kv, "调研日期", "surveyDate");
        put(f, kv, "客户联系人", "contact");
        put(f, kv, "数字化阶段", "digitalStage");
        put(f, kv, "改造意愿度", "willingness");
        put(f, kv, "现有数字化系统", "systems");
        put(f, kv, "优先级", "priority");
        put(f, kv, "初筛结论", "conclusion");
        put(f, kv, "备注", "remark");
        put(f, kv, "数字化基础简述", "digitalBase");
        return Map.of("fields", f);
    }

    private Map<String, String> reportParagraphs(Map<String, String> kv) {
        String name = kv.getOrDefault("enterpriseName", "该企业");
        String industry = kv.getOrDefault("industry", "制造");
        String level = kv.getOrDefault("level", "未评级");
        String total = kv.getOrDefault("totalScore", "0");
        String bestDim = kv.getOrDefault("bestDim", "经营管理数字化");
        String bestScore = kv.getOrDefault("bestDimScore", "0");
        String bestFull = kv.getOrDefault("bestDimFull", "0");
        String worstDim = kv.getOrDefault("worstDim", "生产制造数字化");
        String worstScore = kv.getOrDefault("worstDimScore", "0");
        String worstFull = kv.getOrDefault("worstDimFull", "0");
        String stage = kv.getOrDefault("digitalStage", "单点系统");
        String systems = kv.getOrDefault("systems", "无系统");
        return Map.of(
                "ai:strengths", "该企业在%s维度表现相对领先（得分 %s/%s），已具备%s的基础条件，"
                        .formatted(bestDim, bestScore, bestFull, systems)
                        + "可作为后续改造的切入点和内部示范场景。",
                "ai:gaps", "主要短板集中在%s维度（得分 %s/%s）：%s阶段尚未完成向集成化的演进，"
                        .formatted(worstDim, worstScore, worstFull, stage)
                        + "跨系统的数据流转仍依赖人工，制约了整体数字化水平的提升。",
                "ai:nextSteps", "建议优先围绕%s维度补齐能力，明确牵头人员与预算安排，"
                        .formatted(worstDim)
                        + "分阶段引入可落地的系统模块，并与现有条件衔接，避免重复建设。",
                "ai:overview", "综合评测总分 %s，诊断等级为%s。该%s企业当前处于%s阶段，"
                        .formatted(total, level, industry, stage)
                        + "改造需求明确，具备持续推进数字化转型的可行性。"
        );
    }

    private Map<String, String> declarationSections(Map<String, String> kv) {
        String name = kv.getOrDefault("enterpriseName", "该企业");
        String industry = kv.getOrDefault("industry", "制造");
        String employees = kv.getOrDefault("employeeCount", "");
        String level = kv.getOrDefault("level", "");
        String total = kv.getOrDefault("totalScore", "");
        String stage = kv.getOrDefault("digitalStage", "单点系统");
        String systems = kv.getOrDefault("systems", "无系统");
        String worstDim = kv.getOrDefault("worstDim", "生产制造数字化");
        return Map.ofEntries(
                Map.entry("ai:companyProfile", "%s是一家位于本地从事%s行业经营与生产的企业，现有员工%s人。"
                        .formatted(name, industry, employees)
                        + "企业主营业务稳定，近年来持续关注行业数字化趋势，希望借助数字化手段提升管理与生产效率。"),
                Map.entry("ai:digitalBefore", "改造建设前，企业信息化基础处于%s阶段：%s。"
                        .formatted(stage, systems)
                        + "主要业务数据分散在不同环节，跨部门协同依赖人工汇总，数据难以支撑经营决策。"),
                Map.entry("ai:digitalBuild", "本次改造聚焦%s维度的能力补齐，围绕核心业务流程上线相应系统模块，"
                        .formatted(worstDim)
                        + "打通关键数据链路，建立统一的数据规范与运维机制，实现从单点应用到集成应用的过渡。"),
                Map.entry("ai:benefits", "项目运行后，关键业务流程实现线上化，人工台账比例下降，"
                        + "库存与订单等基础数据的准确性明显提升，为管理层提供了可靠的决策依据；"
                        + "同时员工数字化操作能力得到系统培训，形成了可持续的数字化改进机制。"),
                Map.entry("ai:effectiveness", "数字化成效：流程线上化与数据集成初见成效，评测总分%s（等级%s），"
                        .formatted(total, level) + "经营决策的数据支撑能力增强。"),
                Map.entry("ai:scenarios", "应用场景：以进销存与生产管理为切入场景，逐步延伸至仓储、质量与经营分析，"
                        + "形成可复制的场景化解决方案。"),
                Map.entry("ai:evidence_3_1_1", "产线关键设备已建立数字化台账，核心工序实现电子化记录与状态跟踪，"
                        + "设备台账与运行数据可查询、可导出。"),
                Map.entry("ai:evidence_3_1_2", "产线设备完成联网改造，关键设备数据可采集上传，"
                        + "设备联网率与数据采集覆盖率满足方案目标要求。"),
                Map.entry("ai:evidence_3_1_3", "部署基础网络与安全防护措施，划分办公与生产网络，"
                        + "建立账号权限与定期备份机制，保障业务系统稳定运行。"),
                Map.entry("ai:plan_3_2_1", "完成现状调研与需求梳理，明确改造范围、目标与评价指标，输出实施蓝图。"),
                Map.entry("ai:plan_3_2_2", "统一主数据规范（物料、客户、供应商编码），为系统集成奠定基础。"),
                Map.entry("ai:plan_3_2_3", "完成基础系统选型与采购，签订实施合同，组建项目团队并明确职责分工。"),
                Map.entry("ai:plan_3_2_4", "上线核心业务模块（进销存/生产台账），完成基础数据导入与关键岗位培训。"),
                Map.entry("ai:plan_3_2_5", "打通系统间数据集成，实现关键报表与看板展示，支撑日常经营分析。"),
                Map.entry("ai:plan_3_2_6", "开展试运行与问题收敛，完善制度与流程，固化系统操作规范。"),
                Map.entry("ai:plan_3_2_7", "组织项目验收与复盘，总结成效与不足，制定下一阶段数字化提升计划。")
        );
    }

    private Map<String, Object> optimize(Map<String, String> kv) {
        String instruction = kv.getOrDefault("instruction", "");
        String original = kv.getOrDefault("originalText", "");
        String op;
        String content;
        if (instruction.contains("总结") || instruction.contains("摘要")) {
            op = "append_summary";
            content = "摘要：本报告围绕企业数字化现状、评测得分与改进方向进行了系统梳理；"
                    + "核心结论与建议见正文对应章节，本段由系统按指令生成，未引入外部数据。";
        } else if (instruction.contains("润色") || instruction.contains("改写") || instruction.contains("扩写") || instruction.contains("优化")) {
            op = "rewrite";
            String base = original == null || original.isBlank()
                    ? "（原文为空，请先上传或选择报告文件）"
                    : original;
            content = base + "（已按指令润色：保留原意，突出量化数据与改进重点，删除冗余表述。）";
        } else if (instruction.contains("排版") || instruction.contains("格式")) {
            op = "append_note";
            content = "排版说明：正文标题层级已按“章—节”两级结构组织，表格数据保持原样；"
                    + "如需调整字号与页眉，请在人工优化阶段处理。";
        } else {
            op = "reject";
            content = "该指令超出当前支持范围，可尝试：润色、改写、扩写、总结、排版。";
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("op", op);
        m.put("content", content);
        return m;
    }

    /** Mock 智能体：直接给出最终答案，保证离线/测试也能跑通 ReAct 流程框架。 */
    private Map<String, Object> agent(Map<String, String> kv) {
        String q = kv.getOrDefault("question", "（空）");
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("thought", "演示模型（Mock）不调用工具，直接给出最终回答");
        m.put("final_answer", "（演示模型）已收到你的问题：" + q
                + "。当前为 Mock 模式，未接入真实模型与工具；配置模型注册表后即可获得基于知识库与业务数据的推理回答。");
        return m;
    }

    private Map<String, String> parseLines(String prompt) {
        Map<String, String> kv = new LinkedHashMap<>();
        for (String line : prompt.split("\n")) {
            if (line.startsWith("TASK=")) continue;
            Matcher m = LINE.matcher(line.trim());
            if (m.matches()) {
                kv.putIfAbsent(m.group(1).trim(), m.group(2).trim());
            }
        }
        return kv;
    }

    private String firstLine(String s) {
        int i = s.indexOf('\n');
        return i < 0 ? s : s.substring(0, i);
    }

    private void put(Map<String, String> target, Map<String, String> kv, String key, String field) {
        String v = kv.get(key);
        if (v != null && !v.isBlank()) {
            target.put(field, v);
        }
    }

    @Override
    public boolean isMock() {
        return true;
    }

    @Override
    public String modelInfo(String role) {
        return "mock";
    }
}
