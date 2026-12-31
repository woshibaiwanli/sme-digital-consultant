package com.smeconsultant.agent.tools;

import com.smeconsultant.agent.AgentAttachmentService;
import com.smeconsultant.agent.AgentArtifactService;
import com.smeconsultant.agent.AgentTool;
import com.smeconsultant.agent.ToolContext;
import com.smeconsultant.agent.ToolSupport;
import com.smeconsultant.common.BizException;
import com.smeconsultant.common.ErrorCodes;
import com.smeconsultant.common.Json;
import com.smeconsultant.llm.LlmClient;
import com.smeconsultant.repo.Rows.AgentArtifactRow;
import com.smeconsultant.repo.Rows.StageFileRow;
import com.smeconsultant.workflow.FileService;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 工具：report_optimize —— 对 docx 报告/申报书草稿做受控改写（润色/改写/扩写/总结/排版）。
 * 支持当前对话上传的附件（attachmentId 默认最近一个），或指定企业-项目环节文件（fileId）。
 * 结果作为会话产物（agent_artifact）返回下载入口，不覆盖原文件。
 */
@Component
public class ReportOptimizeTool implements AgentTool {

    private static final String MIME_DOCX =
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document";

    private final AgentAttachmentService attachments;
    private final AgentArtifactService artifacts;
    private final FileService fileService;
    private final LlmClient llm;

    public ReportOptimizeTool(AgentAttachmentService attachments, AgentArtifactService artifacts,
                              FileService fileService, LlmClient llm) {
        this.attachments = attachments;
        this.artifacts = artifacts;
        this.fileService = fileService;
        this.llm = llm;
    }

    @Override
    public String name() {
        return "report_optimize";
    }

    @Override
    public String description() {
        return "对 docx 报告/申报书草稿做受控改写（润色、改写、扩写、总结、排版等），生成一个新文件作为可下载产物（不覆盖原文件）。可用当前对话附件（attachmentId，默认最近一个）或企业-项目文件（fileId）。仅支持 .docx。";
    }

    @Override
    public String argsSpec() {
        return "{\"instruction\":\"修改要求，如：润色全文 / 总结成一段 / 扩写第一部分 / 调整格式\",\"attachmentId\":\"可选，当前对话附件编号\",\"fileId\":\"可选，企业-项目文件编号（enterprise_detail 中的 fileId）\"}";
    }

    @Override
    public String execute(Map<String, Object> args, ToolContext ctx) {
        String instruction = ToolSupport.strOr(args, "instruction", "");
        if (instruction.isEmpty()) {
            instruction = ToolSupport.strOr(args, "requirement", "");
        }
        if (instruction.isEmpty()) {
            return "ERROR: 缺少 instruction（需要怎样修改，如：润色、总结、扩写、排版）";
        }
        if (ctx.conversationId() == null) {
            return "ERROR: 报告改写只能在对话中执行";
        }
        Long fileId = ToolSupport.longOrNull(args, "fileId");
        Long attachmentId = ToolSupport.longOrNull(args, "attachmentId");
        byte[] source;
        String sourceName;
        try {
            if (fileId != null) {
                StageFileRow f = fileService.getFile(fileId);
                sourceName = f.fileName();
                if (sourceName == null || !sourceName.toLowerCase().endsWith(".docx")) {
                    return "ERROR: 报告改写目前仅支持 .docx 文件，当前文件是 " + sourceName;
                }
                source = fileService.readFile(fileId);
            } else {
                AgentAttachmentService.Attachment att = attachments.resolve(ctx.conversationId(), attachmentId, ctx.userId());
                if (!"docx".equals(att.ext())) {
                    return "ERROR: 报告改写目前仅支持 .docx 文件，当前附件是 ." + att.ext();
                }
                source = att.bytes();
                sourceName = att.name();
            }
        } catch (BizException e) {
            return "ERROR: " + e.getMessage();
        }

        List<String> paragraphs = readParagraphs(source);
        String original = paragraphs.stream()
                .filter(p -> !p.startsWith("第") && !p.matches("\\d+[\\.、].*") && !p.contains("模板版本"))
                .findFirst().orElse("");
        if (original.isBlank()) {
            return "ERROR: 文档中没有可修改的正文段落";
        }
        String system = """
                你是报告修改助手。只输出一个 JSON 对象，不要输出任何其他文字或 markdown 代码块，格式：
                {"op":"append_summary|rewrite|append_note","content":"生成的文本"}
                规则：指令含"总结/摘要"→ op=append_summary；含"润色/改写/扩写/优化"→ op=rewrite；
                含"排版/格式"→ op=append_note。op=rewrite 时 content 为 originalText 润色后的完整段落（保留原意）；
                其余 op 时 content 为要追加的新段落。只基于 originalText 与指令，不得引入外部事实。""";
        String json = llm.completeJson("optimize", system,
                "TASK=optimize\ninstruction: " + instruction + "\noriginalText: " + original + "\n");
        JsonNode node = Json.readTree(json);
        if (node == null || !node.isObject()) {
            throw new BizException(ErrorCodes.AI_OUTPUT_UNPARSABLE, "修改结果无法解析，请重试");
        }
        String op = node.path("op").asText("append_note");
        String content = node.path("content").asText("");
        if (content == null || content.isBlank()) {
            throw new BizException(ErrorCodes.AI_OUTPUT_UNPARSABLE, "模型未返回修改内容，请重试");
        }
        byte[] out = applyEdit(source, op, content);
        AgentArtifactRow artifact;
        try {
            String outName = "报告-修改后-" + sourceName.replaceAll("\\.docx$", "") + ".docx";
            if (outName.length() > 180) {
                outName = "报告-修改后.docx";
            }
            artifact = artifacts.save(ctx.conversationId(), ctx.runId(), ctx.userId(), outName, MIME_DOCX, out);
        } finally {
            // no-op: 失败时由异常上抛，不产生半成品下载记录
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("artifactId", artifact.id());
        result.put("name", artifact.name());
        result.put("op", op);
        result.put("sizeBytes", artifact.sizeBytes());
        result.put("note", "已生成修改稿，可在对话下方“生成的文件”下载；原文件未被修改");
        return Json.write(result);
    }

    private List<String> readParagraphs(byte[] docx) {
        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(docx))) {
            List<String> list = new ArrayList<>();
            for (XWPFParagraph p : doc.getParagraphs()) {
                if (p.getText() != null && !p.getText().isBlank()) {
                    list.add(p.getText());
                }
            }
            return list;
        } catch (IOException e) {
            throw new BizException(ErrorCodes.FILE_PARSE_FAILED, "报告解析失败，请确认文件为有效 docx");
        }
    }

    private byte[] applyEdit(byte[] source, String op, String content) {
        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(source))) {
            if ("rewrite".equals(op)) {
                for (XWPFParagraph p : doc.getParagraphs()) {
                    String t = p.getText();
                    if (t != null && !t.isBlank() && !t.startsWith("第") && !t.matches("\\d+[\\.、].*")
                            && !t.contains("模板版本")) {
                        if (!p.getRuns().isEmpty()) {
                            p.getRuns().get(0).setText(content, 0);
                            for (int i = 1; i < p.getRuns().size(); i++) {
                                p.getRuns().get(i).setText("", 0);
                            }
                        }
                        break;
                    }
                }
            } else {
                doc.createParagraph().createRun().setText(content);
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            doc.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new BizException(ErrorCodes.FILE_PARSE_FAILED, "报告修改失败");
        }
    }
}
