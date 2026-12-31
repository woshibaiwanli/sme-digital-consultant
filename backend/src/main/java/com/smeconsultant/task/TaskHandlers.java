package com.smeconsultant.task;

import com.smeconsultant.repo.Rows.TaskRow;
import org.springframework.stereotype.Component;

/**
 * 任务类型 → 处理器分发。
 */
@Component
public class TaskHandlers {

    private final com.smeconsultant.service.ScreeningService screening;
    private final com.smeconsultant.service.InterviewService interview;
    private final com.smeconsultant.service.SolutionService solution;
    private final com.smeconsultant.service.DeclarationService declaration;
    private final com.smeconsultant.service.AssistantService assistant;

    public TaskHandlers(com.smeconsultant.service.ScreeningService screening,
                        com.smeconsultant.service.InterviewService interview,
                        com.smeconsultant.service.SolutionService solution,
                        com.smeconsultant.service.DeclarationService declaration,
                        com.smeconsultant.service.AssistantService assistant) {
        this.screening = screening;
        this.interview = interview;
        this.solution = solution;
        this.declaration = declaration;
        this.assistant = assistant;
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
            default -> tasksFailUnknown(t);
        }
    }

    private void tasksFailUnknown(TaskRow t) {
        throw new com.smeconsultant.common.BizException(
                com.smeconsultant.common.ErrorCodes.INTERNAL_ERROR,
                "未知任务类型：" + t.taskType());
    }
}
