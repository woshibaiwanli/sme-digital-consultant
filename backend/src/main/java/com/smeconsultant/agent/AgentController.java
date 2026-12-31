package com.smeconsultant.agent;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 智能体接口：运行记录与推理步骤查询、可用工具清单。
 */
@RestController
public class AgentController {

    private final AgentRunService runService;
    private final ToolRegistry tools;

    public AgentController(AgentRunService runService, ToolRegistry tools) {
        this.runService = runService;
        this.tools = tools;
    }

    @GetMapping("/api/agent/runs/{id}")
    public Map<String, Object> run(@PathVariable long id) {
        return runService.runWithSteps(id);
    }

    @GetMapping("/api/agent/runs/by-task/{taskId}")
    public Map<String, Object> runByTask(@PathVariable long taskId) {
        return runService.runByTask(taskId);
    }

    @GetMapping("/api/agent/tools")
    public List<Map<String, String>> tools() {
        return tools.listForUi();
    }
}
