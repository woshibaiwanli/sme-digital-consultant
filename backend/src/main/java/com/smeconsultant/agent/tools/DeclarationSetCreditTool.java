package com.smeconsultant.agent.tools;

import com.smeconsultant.agent.AgentTool;
import com.smeconsultant.agent.ToolContext;
import com.smeconsultant.agent.ToolSupport;
import com.smeconsultant.common.BizException;
import com.smeconsultant.common.Json;
import com.smeconsultant.repo.CoreRepo;
import com.smeconsultant.workflow.DeclarationService;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 工具：declaration_set_credit —— 设置/修改统一社会信用代码（回写企业主档，同企业所有项目共用）。
 */
@Component
public class DeclarationSetCreditTool implements AgentTool {

    private final DeclarationService declaration;
    private final CoreRepo core;

    public DeclarationSetCreditTool(DeclarationService declaration, CoreRepo core) {
        this.declaration = declaration;
        this.core = core;
    }

    @Override
    public String name() {
        return "declaration_set_credit";
    }

    @Override
    public String description() {
        return "设置企业-项目（epId）关联企业的统一社会信用代码（1–30 位字母或数字，必填）。会回写企业主档，影响该企业所有项目及后续生成的申报书；修改前建议向用户确认。";
    }

    @Override
    public String argsSpec() {
        return "{\"epId\":\"企业-项目编号（必填）\",\"creditCode\":\"统一社会信用代码（1–30 位字母数字）\"}";
    }

    @Override
    public String execute(Map<String, Object> args, ToolContext ctx) {
        long epId = ToolSupport.reqLong(args, "epId", "企业-项目编号");
        String code = ToolSupport.strOr(args, "creditCode", "");
        if (core.getEp(epId).isEmpty()) {
            return "ERROR: 企业项目不存在（epId=" + epId + "）";
        }
        try {
            declaration.setCreditCode(epId, code, ctx.userId());
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("saved", true);
            out.put("epId", epId);
            out.put("creditCode", code);
            out.put("note", "统一社会信用代码已保存，可调用 declaration_generate 生成申报书");
            return Json.write(out);
        } catch (BizException e) {
            return "ERROR: " + e.getMessage();
        }
    }
}
