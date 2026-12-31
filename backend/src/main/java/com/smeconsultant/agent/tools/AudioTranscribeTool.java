package com.smeconsultant.agent.tools;

import com.smeconsultant.agent.AgentAttachmentService;
import com.smeconsultant.agent.AgentTool;
import com.smeconsultant.agent.ToolContext;
import com.smeconsultant.agent.ToolSupport;
import com.smeconsultant.common.BizException;
import com.smeconsultant.common.ErrorCodes;
import com.smeconsultant.common.Json;
import com.smeconsultant.llm.AsrClient;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * 工具：audio_transcribe —— 对当前对话上传的音频（wav/mp3，≤50MB）做语音转文字并整理成文稿。
 * 转写结果仅作为回答返回，不回写任何报告。
 */
@Component
public class AudioTranscribeTool implements AgentTool {

    private static final Set<String> EXTS = Set.of("wav", "mp3");

    private final AgentAttachmentService attachments;
    private final AsrClient asr;

    public AudioTranscribeTool(AgentAttachmentService attachments, AsrClient asr) {
        this.attachments = attachments;
        this.asr = asr;
    }

    @Override
    public String name() {
        return "audio_transcribe";
    }

    @Override
    public String description() {
        return "对当前对话中的音频附件（wav/mp3，单个≤50MB）进行语音转文字并整理成文稿，结果仅在对话中返回（不回写报告）。attachmentId 不传时使用最近上传的附件。";
    }

    @Override
    public String argsSpec() {
        return "{\"attachmentId\":\"音频附件编号（可选，默认最近上传的附件）\"}";
    }

    @Override
    public String execute(Map<String, Object> args, ToolContext ctx) {
        Long attId = ToolSupport.longOrNull(args, "attachmentId");
        try {
            AgentAttachmentService.Attachment att = attachments.resolve(ctx.conversationId(), attId, ctx.userId());
            if (!EXTS.contains(att.ext())) {
                return "ERROR: 语音转文字仅支持 wav / mp3 音频，当前附件是 ." + att.ext();
            }
            String text = asr.transcribe("asr", att.bytes(), att.name(), null);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("file", att.name());
            out.put("text", text);
            out.put("note", "转写完成（仅返回文本，未回写任何报告）");
            return Json.write(out);
        } catch (BizException e) {
            return "ERROR: " + e.getMessage();
        } catch (Exception e) {
            throw new BizException(ErrorCodes.ASR_FAILED, "语音转写失败，请稍后重试");
        }
    }
}
