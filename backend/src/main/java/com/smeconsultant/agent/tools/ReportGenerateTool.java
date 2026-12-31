package com.smeconsultant.agent.tools;

import com.smeconsultant.agent.AgentTool;
import com.smeconsultant.agent.ToolContext;
import com.smeconsultant.agent.ToolSupport;
import com.smeconsultant.common.BizException;
import com.smeconsultant.common.Json;
import com.smeconsultant.repo.CoreRepo;
import com.smeconsultant.repo.TaskRepo;
import com.smeconsultant.workflow.InterviewService;
import com.smeconsultant.workflow.StatusService;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 工具：report_generate —— 提交诊断报告生成任务（模板渲染 + AI 段落，异步执行）。
 */
@Component
public class ReportGenerateTool implements AgentTool {

    private final InterviewService interview;
    private final StatusService status;
    private final CoreRepo core;
    private final TaskRepo tasks;

    public ReportGenerateTool(InterviewService interview, StatusService status, CoreRepo core, TaskRepo tasks) {
        this.interview = interview;
        this.status = status;
        this.core = core;
        this.tasks = tasks;
    }

    @Override
    public String name() {
        return "report_generate";
    }

    @Override
    public String description() {
        return "为已完成评分的企业-项目（epId）提交“诊断报告生成”后台任务（生成 docx 报告并回填诊断等级，进度可在对话中查看）。需已通过 interview_score 完成评测表评分。";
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
            status.requireCanEnterInterview(epId);
            long taskId = interview.generateReport(epId, ctx.userId());
            tasks.bindAgentRunIfAbsent(taskId, ctx.runId());
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("taskId", taskId);
            out.put("epId", epId);
            out.put("note", "诊断报告生成任务已提交（后台执行，通常 10–40 秒）。完成后可用 enterprise_detail 查看诊断等级与报告文件");
            return Json.write(out);
        } catch (BizException e) {
            return "ERROR: " + e.getMessage();
        }
    }
}
