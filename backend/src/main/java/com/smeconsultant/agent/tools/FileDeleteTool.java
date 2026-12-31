package com.smeconsultant.agent.tools;

import com.smeconsultant.agent.AgentTool;
import com.smeconsultant.agent.ToolContext;
import com.smeconsultant.agent.ToolSupport;
import com.smeconsultant.common.BizException;
import com.smeconsultant.common.Json;
import com.smeconsultant.repo.Rows.StageFileRow;
import com.smeconsultant.workflow.FileService;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 工具：file_delete —— 删除企业-项目的某个环节文件（不可逆；删除后进度按剩余有效文件自动推导）。
 */
@Component
public class FileDeleteTool implements AgentTool {

    private final FileService fileService;

    public FileDeleteTool(FileService fileService) {
        this.fileService = fileService;
    }

    @Override
    public String name() {
        return "file_delete";
    }

    @Override
    public String description() {
        return "删除企业-项目的某个文件（fileId 来自 enterprise_detail 的文件列表，不可恢复；删除后若该环节已无有效文件，进度会自动回退）。仅在用户明确要求删除时调用，否则先向用户确认文件与影响。";
    }

    @Override
    public String argsSpec() {
        return "{\"fileId\":\"文件编号（必填，来自 enterprise_detail）\"}";
    }

    @Override
    public String execute(Map<String, Object> args, ToolContext ctx) {
        long fileId = ToolSupport.reqLong(args, "fileId", "文件编号");
        try {
            StageFileRow f = fileService.getFile(fileId);
            fileService.delete(fileId, ctx.userId());
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("deleted", true);
            out.put("fileId", fileId);
            out.put("epId", f.enterpriseProjectId());
            out.put("name", f.fileName());
            out.put("stage", f.stage());
            out.put("note", "文件已删除；进度与看板数据已按剩余有效文件自动重新推导");
            return Json.write(out);
        } catch (BizException e) {
            return "ERROR: " + e.getMessage();
        }
    }
}
