package com.smeconsultant.agent.tools;

import com.smeconsultant.agent.AgentTool;
import com.smeconsultant.agent.ToolContext;
import com.smeconsultant.agent.ToolSupport;
import com.smeconsultant.common.BizException;
import com.smeconsultant.common.Json;
import com.smeconsultant.repo.CoreRepo;
import com.smeconsultant.repo.TaskRepo;
import com.smeconsultant.workflow.DeclarationService;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 工具：declaration_generate —— 提交“系统字段填充 + AI 生成申报书”后台任务。
 * 需已有解决方案与统一社会信用代码。
 */
@Component
public class DeclarationGenerateTool implements AgentTool {

    private final DeclarationService declaration;
    private final CoreRepo core;
    private final TaskRepo tasks;

    public DeclarationGenerateTool(DeclarationService declaration, CoreRepo core, TaskRepo tasks) {
        this.declaration = declaration;
        this.core = core;
        this.tasks = tasks;
    }

    @Override
    public String name() {
        return "declaration_generate";
    }

    @Override
    public String description() {
        return "为有解决方案的企业-项目（epId）提交“生成申报书”后台任务：按模板填充系统字段并由 AI 生成 16 个章节（生成稿不占 5 个附件额度）。需已设置统一社会信用代码（declaration_set_credit）。";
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
            long taskId = declaration.generate(epId, ctx.userId());
            tasks.bindAgentRunIfAbsent(taskId, ctx.runId());
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("taskId", taskId);
            out.put("epId", epId);
            out.put("note", "申报书生成任务已提交（后台执行，通常 20–60 秒）。完成后可用 enterprise_detail 查看文件，下载入口会出现在对话中");
            return Json.write(out);
        } catch (BizException e) {
            return "ERROR: " + e.getMessage();
        }
    }
}
