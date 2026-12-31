package com.smeconsultant.workflow;

import com.smeconsultant.agent.AgentRunService;
import com.smeconsultant.repo.Rows.TaskRow;
import org.springframework.stereotype.Component;

/**
 * 任务类型 → 处理器分发。
 */
@Component
public class TaskHandlers {

    private final com.smeconsultant.workflow.ScreeningService screening;
    private final com.smeconsultant.workflow.InterviewService interview;
    private final com.smeconsultant.workflow.SolutionService solution;
    private final com.smeconsultant.workflow.DeclarationService declaration;
    private final com.smeconsultant.assistant.AssistantService assistant;
    private final AgentRunService agentRunService;

    public TaskHandlers(com.smeconsultant.workflow.ScreeningService screening,
                        com.smeconsultant.workflow.InterviewService interview,
                        com.smeconsultant.workflow.SolutionService solution,
                        com.smeconsultant.workflow.DeclarationService declaration,
                        com.smeconsultant.assistant.AssistantService assistant,
                        AgentRunService agentRunService) {
        this.screening = screening;
        this.interview = interview;
        this.solution = solution;
        this.declaration = declaration;
        this.assistant = assistant;
        this.agentRunService = agentRunService;
    }

    public void run(TaskRow t) {
        switch (t.taskType()) {
            case "SCREEN_EXTRACT" -> screening.runExtract(t);
            case "SURVEY_PARSE" -> interview.runParse(t);
            case "REPORT_GENERATE" -> interview.runReport(t);
            case "SOLUTION_GENERATE" -> solution.runGenerate(t);
            case "DECLARATION_GENERATE" -> declaration.runGenerate(t);
            case "REPORT_OPTIMIZE" -> assistant.runOptimize(t);
            case "ASR_TRANSCRIBE" -> assistant.runTranscribe(t);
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
