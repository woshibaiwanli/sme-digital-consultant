package com.smeconsultant.agent.tools;

import com.smeconsultant.agent.AgentTool;
import com.smeconsultant.agent.ToolContext;
import com.smeconsultant.common.Json;
import com.smeconsultant.repo.CoreRepo;
import com.smeconsultant.repo.Rows.PolicyRow;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 工具：policy_list —— 列出政策项目（新建企业-项目时需要指定政策项目）。
 */
@Component
public class PolicyListTool implements AgentTool {

    private final CoreRepo core;

    public PolicyListTool(CoreRepo core) {
        this.core = core;
    }

    @Override
    public String name() {
        return "policy_list";
    }

    @Override
    public String description() {
        return "列出全部政策项目（编号、名称、类型、区域、起止日期）。新建企业-项目或不清楚有哪些政策项目时调用。";
    }

    @Override
    public String argsSpec() {
        return "{}";
    }

    @Override
    public String execute(Map<String, Object> args, ToolContext ctx) {
        List<PolicyRow> list = core.listPolicies();
        return Json.write(Map.of("total", list.size(), "items", list));
    }
}
