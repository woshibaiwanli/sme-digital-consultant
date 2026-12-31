package com.smeconsultant.agent.tools;

import com.smeconsultant.agent.AgentTool;
import com.smeconsultant.agent.ToolContext;
import com.smeconsultant.agent.ToolSupport;
import com.smeconsultant.common.BizException;
import com.smeconsultant.common.ErrorCodes;
import com.smeconsultant.common.Json;
import com.smeconsultant.repo.CoreRepo;
import com.smeconsultant.repo.Rows.UserRow;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 工具：policy_create —— 新建政策项目（仅管理员 / 项目经理）。
 */
@Component
public class PolicyCreateTool implements AgentTool {

    private final CoreRepo core;

    public PolicyCreateTool(CoreRepo core) {
        this.core = core;
    }

    @Override
    public String name() {
        return "policy_create";
    }

    @Override
    public String description() {
        return "新建政策项目（仅系统管理员、项目经理可用）。编号 code 与名称 name 必填；type 默认“数转”；日期格式 yyyy-MM-dd，可空。";
    }

    @Override
    public String argsSpec() {
        return "{\"code\":\"政策编号，如 P-2027-01\",\"name\":\"政策名称\",\"type\":\"类型，默认 数转\",\"region\":\"区域，可选\",\"startDate\":\"开始日期 yyyy-MM-dd，可选\",\"endDate\":\"结束日期 yyyy-MM-dd，可选\",\"description\":\"说明，可选\"}";
    }

    @Override
    public String execute(Map<String, Object> args, ToolContext ctx) {
        UserRow user = core.findUserById(ctx.userId() == null ? -1 : ctx.userId()).orElse(null);
        if (user == null || (!"ADMIN".equals(user.role()) && !"PROJECT_MANAGER".equals(user.role()))) {
            return "ERROR: 仅系统管理员或项目经理可以创建政策项目";
        }
        String code = ToolSupport.strOr(args, "code", "");
        String name = ToolSupport.strOr(args, "name", "");
        if (code.isEmpty() || name.isEmpty()) {
            return "ERROR: 缺少必填参数 code（政策编号）或 name（政策名称）";
        }
        if (core.findPolicyByCode(code).isPresent()) {
            return "ERROR: 政策项目编号 " + code + " 已存在，请换一个编号或先调用 policy_list 查看";
        }
        LocalDate start = parseDate(ToolSupport.str(args, "startDate"));
        LocalDate end = parseDate(ToolSupport.str(args, "endDate"));
        String type = ToolSupport.strOr(args, "type", "数转");
        try {
            long id = core.insertPolicy(code, name, type, ToolSupport.str(args, "region"), start, end,
                    ToolSupport.str(args, "description"), ctx.userId());
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("id", id);
            out.put("code", code);
            out.put("name", name);
            out.put("type", type);
            out.put("note", "政策项目已创建，可用于 enterprise_create");
            return Json.write(out);
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            if (e.getMessage() != null && e.getMessage().toLowerCase().contains("duplicate")) {
                return "ERROR: 政策项目编号或名称重复，请检查";
            }
            throw e;
        }
    }

    private LocalDate parseDate(String s) {
        if (s == null || s.isBlank()) return null;
        try {
            return LocalDate.parse(s.trim());
        } catch (Exception e) {
            throw new BizException(ErrorCodes.PARAM_INVALID, "日期格式应为 yyyy-MM-dd：" + s);
        }
    }
}
