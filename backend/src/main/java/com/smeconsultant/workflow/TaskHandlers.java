package com.smeconsultant.workflow;

import com.smeconsultant.agent.AgentRunService;
import com.smeconsultant.repo.Rows.TaskRow;
import org.springframework.stereotype.Component;

/**
 * 任务类型 → 处理器分发。
 * 报告改写 / 语音转写已收敛为智能体同步工具（report_optimize / audio_transcribe），不再有独立任务类型。
 */
@Component
public class TaskHandlers {

    private final ScreeningService screening;
    private final InterviewService interview;
    private final SolutionService solution;
    private final DeclarationService declaration;
    private final AgentRunService agentRunService;

    public TaskHandlers(ScreeningService screening, InterviewService interview,
                        SolutionService solution, DeclarationService declaration,
                        AgentRunService agentRunService) {
        this.screening = screening;
        this.interview = interview;
        this.solution = solution;
        this.declaration = declaration;
        this.agentRunService = agentRunService;
    }

    public void run(TaskRow t) {
        switch (t.taskType()) {
            case "SCREEN_EXTRACT" -> screening.runExtract(t);
            case "SURVEY_PARSE" -> interview.runParse(t);
            case "REPORT_GENERATE" -> interview.runReport(t);
            case "SOLUTION_GENERATE" -> solution.runGenerate(t);
            case "DECLARATION_GENERATE" -> declaration.runGenerate(t);
            case "AGENT_RUN" -> agentRunService.execute(Long.parseLong(t.bizRef()), t.id());
            default -> tasksFailUnknown(t);
        }
    }

    private void tasksFailUnknown(TaskRow t) {
        throw new com.smeconsultant.common.BizException(
                com.smeconsultant.common.ErrorCodes.INTERNAL_ERROR,
                "未知任务类型：" + t.taskType());
    }
}
