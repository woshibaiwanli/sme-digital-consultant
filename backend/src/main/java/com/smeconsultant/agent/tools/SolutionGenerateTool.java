package com.smeconsultant.agent.tools;

import com.smeconsultant.agent.AgentTool;
import com.smeconsultant.agent.ToolContext;
import com.smeconsultant.agent.ToolSupport;
import com.smeconsultant.common.BizException;
import com.smeconsultant.common.Json;
import com.smeconsultant.repo.CoreRepo;
import com.smeconsultant.repo.TaskRepo;
import com.smeconsultant.workflow.SolutionService;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 工具：solution_generate —— 提交“智能生成解决方案”后台任务。
 * 准入 gate（诊断等级存在且为一级）在后端强制校验；二级及以上会被拒绝但可改为上传方案。
 */
@Component
public class SolutionGenerateTool implements AgentTool {

    private final SolutionService solution;
    private final CoreRepo core;
    private final TaskRepo tasks;

    public SolutionGenerateTool(SolutionService solution, CoreRepo core, TaskRepo tasks) {
        this.solution = solution;
        this.core = core;
        this.tasks = tasks;
    }

    @Override
    public String name() {
        return "solution_generate";
    }

    @Override
    public String description() {
        return "为有诊断报告的企业-项目（epId）提交“智能生成解决方案”后台任务：按诊断等级准入（仅一级可智能生成；二级及以上会拒绝）和评测表“现有数字化系统”映射三套模板之一（已有ERP/已有财务/无系统）。";
    }

    @Override
    public String argsSpec() {
        return "{\"epId\":\"企业-项目编号（必填）\"}";
    }

    @Override
    public String execute(Map<String, Object> args, ToolContext ctx) {
        long epId = ToolSupport.reqLong(args, "epId", "企业-项目编号");
        if (core.getEp(epId).isEmpty()) {
            return "ERROR: 企业项目不存在（epId=" + epId + "）";
        }
        try {
            long taskId = solution.generate(epId, ctx.userId());
            tasks.bindAgentRunIfAbsent(taskId, ctx.runId());
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("taskId", taskId);
            out.put("epId", epId);
            out.put("note", "解决方案生成任务已提交（后台执行）。完成后可用 enterprise_detail 查看方案文件；如被准入规则拒绝，可改用 solution_upload 人工上传方案");
            return Json.write(out);
        } catch (BizException e) {
            return "ERROR: " + e.getMessage();
        }
    }
}
