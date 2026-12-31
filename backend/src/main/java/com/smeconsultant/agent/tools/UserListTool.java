package com.smeconsultant.agent.tools;

import com.smeconsultant.agent.AgentTool;
import com.smeconsultant.agent.ToolContext;
import com.smeconsultant.common.Json;
import com.smeconsultant.repo.CoreRepo;
import com.smeconsultant.repo.Rows.UserRow;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 工具：user_list —— 查看系统用户（仅管理员）。
 */
@Component
public class UserListTool implements AgentTool {

    private static final Map<String, String> ROLE_LABELS = Map.of(
            "ADMIN", "系统管理员",
            "CUSTOMER_MANAGER", "客户经理",
            "SOLUTION_MANAGER", "解决方案经理",
            "PROJECT_MANAGER", "项目经理");

    private final CoreRepo core;

    public UserListTool(CoreRepo core) {
        this.core = core;
    }

    @Override
    public String name() {
        return "user_list";
    }

    @Override
    public String description() {
        return "查看系统用户列表（仅系统管理员可用）：用户名、姓名、角色、组织。";
    }

    @Override
    public String argsSpec() {
        return "{}";
    }

    @Override
    public String execute(Map<String, Object> args, ToolContext ctx) {
        UserRow me = core.findUserById(ctx.userId() == null ? -1 : ctx.userId()).orElse(null);
        if (me == null || !"ADMIN".equals(me.role())) {
            return "ERROR: 仅系统管理员可以查看用户列表";
        }
        List<Map<String, Object>> users = core.listUsers();
        var out = new java.util.ArrayList<Map<String, Object>>();
        for (Map<String, Object> u : users) {
            Map<String, Object> m = new java.util.LinkedHashMap<>();
            m.put("username", String.valueOf(u.get("username")));
            m.put("displayName", u.get("displayName") == null ? "" : String.valueOf(u.get("displayName")));
            m.put("role", ROLE_LABELS.getOrDefault(String.valueOf(u.get("role")), String.valueOf(u.get("role"))));
            m.put("orgName", u.get("orgName") == null ? "" : String.valueOf(u.get("orgName")));
            out.add(m);
        }
        Map<String, Object> result = new java.util.LinkedHashMap<>();
        result.put("total", out.size());
        result.put("items", out);
        return Json.write(result);
    }
}
