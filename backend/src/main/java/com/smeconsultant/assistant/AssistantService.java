package com.smeconsultant.assistant;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.smeconsultant.llm.AsrClient;
import com.smeconsultant.llm.LlmClient;
import com.smeconsultant.common.BizException;
import com.smeconsultant.common.ErrorCodes;
import com.smeconsultant.agent.AgentRunService;
import com.smeconsultant.infra.StorageService;
import com.smeconsultant.repo.AiRepo;
import com.smeconsultant.workflow.FileService;
import com.smeconsultant.workflow.GenSupport;
import com.smeconsultant.workflow.ScreeningService;
import com.smeconsultant.workflow.TaskService;
import com.smeconsultant.repo.Rows.ConversationRow;
import com.smeconsultant.repo.Rows.MessageRow;
import com.smeconsultant.repo.Rows.TaskRow;
import com.smeconsultant.repo.TaskRepo;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 智能体助手：会话持久化（仅创建人可见，互看 403）+ 三类能力路由：
 * <ul>
 *   <li>上传报告 + 润色/改写/扩写/总结/排版指令 → 报告修改任务（REPORT_OPTIMIZE）；</li>
 *   <li>其他提问 → ReAct 智能体（AGENT_RUN，可调用知识库/企业查询/看板统计工具，步骤落库可回看）；</li>
 *   <li>上传音频 → 语音转写任务（ASR_TRANSCRIBE）。</li>
 * </ul>
 * 全部异步执行：提交后可离开、进度可见、失败可重试（状态落库 ai_task / agent_run）。
 */
@Service
public class AssistantService {

    private static final Pattern SUPPORTED = Pattern.compile("润色|改写|扩写|优化|总结|摘要|排版|格式");

    private final AiRepo aiRepo;
    private final TaskRepo tasks;
    private final TaskService taskService;
    private final FileService fileService;
    private final StorageService storage;
    private final LlmClient llm;
    private final AsrClient asr;
    private final AgentRunService agentRunService;
    private final ObjectMapper om = new ObjectMapper();

    public AssistantService(AiRepo aiRepo, TaskRepo tasks, TaskService taskService,
                            FileService fileService, StorageService storage,
                            LlmClient llm, AsrClient asr, AgentRunService agentRunService) {
        this.aiRepo = aiRepo;
        this.tasks = tasks;
        this.taskService = taskService;
        this.fileService = fileService;
        this.storage = storage;
        this.llm = llm;
        this.asr = asr;
        this.agentRunService = agentRunService;
    }

    // ---- 会话 ----
    public long createConversation(Long epId, Long userId, String title) {
        String t = title == null || title.isBlank()
                ? "对话 " + LocalDateTime.now().format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))
                : title;
        return aiRepo.insertConversation(epId, userId, t);
    }

    public List<ConversationRow> listConversations(long userId) {
        return aiRepo.listConversations(userId);
    }

    public void deleteConversation(long id, long userId) {
        requireOwner(id, userId);
        aiRepo.softDeleteConversation(id, userId);
    }

    /** 消息 + 关联任务状态（失败原因可回看）。 */
    public List<Map<String, Object>> messages(long convId, long userId) {
        requireOwner(convId, userId);
        List<Map<String, Object>> out = new ArrayList<>();
        for (MessageRow m : aiRepo.listMessages(convId)) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", m.id());
            row.put("role", m.role());
            row.put("content", m.content());
            row.put("createdAt", m.createdAt());
            row.put("fileRef", GenSupport.Jsons.read(m.fileRef()));
            if (m.taskId() != null) {
                tasks.find(m.taskId()).ifPresent(task -> {
                    Map<String, Object> t = new LinkedHashMap<>();
                    t.put("id", task.id());
                    t.put("taskType", task.taskType());
                    t.put("status", task.status());
                    t.put("progress", task.progress());
                    t.put("stage", task.stage());
                    t.put("errorCode", task.errorCode());
                    t.put("errorMsg", task.errorMsg());
                    t.put("retryable", task.retryable());
                    row.put("task", t);
                });
            }
            out.add(row);
        }
        return out;
    }

    private ConversationRow requireOwner(long convId, long userId) {
        ConversationRow c = aiRepo.findConversation(convId)
                .orElseThrow(() -> new BizException(ErrorCodes.TASK_NOT_FOUND, "会话不存在或已删除"));
        if (c.ownerId() == null || c.ownerId() != userId) {
            throw new BizException(ErrorCodes.AUTH_NO_PERMISSION, "会话仅创建人可见");
        }
        return c;
    }

    // ---- 消息与意图 ----
    public Map<String, Object> postMessage(long convId, Long userId, String content,
                                           Long sourceFileId) {
        requireOwner(convId, userId);
        String text = content == null ? "" : content.trim();
        long userMsgId = aiRepo.insertMessage(convId, "USER", text, null,
                sourceFileId == null ? null : "{\"sourceFileId\":%d}".formatted(sourceFileId));
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("messageId", userMsgId);
        if (text.isEmpty()) {
            resp.put("unsupported", true);
            resp.put("replyId", aiRepo.insertMessage(convId, "ASSISTANT",
                    "请输入优化要求后再发送。", null, null));
            return resp;
        }
        boolean hasSource = sourceFileId != null || lastFileKey(convId) != null;
        if (hasSource && SUPPORTED.matcher(text).find()) {
            // 路径一：报告修改（上传了报告文件 + 明确的改写指令）
            String hash = ScreeningService.sha256((convId + "|" + text + "|" + sourceFileId)
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8));
            long taskId = taskService.create("REPORT_OPTIMIZE", null, null, hash, userId);
            tasks.updateBizRef(taskId, convId + ":" + userMsgId);
            long replyId = aiRepo.insertMessage(convId, "ASSISTANT",
                    llm.isMock() ? "正在按指令处理报告（演示模型），可稍后回来查看结果……" : "正在按指令处理报告，可稍后回来查看结果……",
                    taskId, null);
            resp.put("taskId", taskId);
            resp.put("replyId", replyId);
        } else {
            // 路径二：ReAct 智能体（可调用 kb_search / enterprise_lookup / funnel_stats 工具）
            long replyId = aiRepo.insertMessage(convId, "ASSISTANT", "正在推理…（智能体运行中）", null, null);
            long runId = agentRunService.startRun(convId, userId, text, replyId);
            long taskId = taskService.create("AGENT_RUN", null, null, null, userId);
            tasks.updateBizRef(taskId, String.valueOf(runId));
            aiRepo.updateMessageTask(replyId, taskId);
            resp.put("replyId", replyId);
            resp.put("taskId", taskId);
            resp.put("agentRunId", runId);
            resp.put("mode", "agent");
        }
        return resp;
    }

    /** 上传报告文件到会话（doc/docx，≤50MB，单条消息 1 个文件）。 */
    public Map<String, Object> uploadReport(long convId, MultipartFile file, Long userId) {
        requireOwner(convId, userId);
        if (file == null || file.isEmpty()) {
            throw new BizException(ErrorCodes.FILE_EMPTY, "请选择要上传的文件");
        }
        String ext = FileService.extOf(file.getOriginalFilename() == null ? "" : file.getOriginalFilename());
        if (!FileService.DOC_DOCX.contains(ext)) {
            throw new BizException(ErrorCodes.FILE_FORMAT_UNSUPPORTED, "文件格式不支持，请重新上传");
        }
        if (file.getSize() > 50 * FileService.MB) {
            throw new BizException(ErrorCodes.FILE_SIZE_EXCEEDED, "文件大小超过限制，请检查后重新上传");
        }
        String key = storage.save(null, "conv" + convId, file);
        Map<String, Object> ref = Map.of("key", key,
                "name", StorageService.sanitize(file.getOriginalFilename()), "size", file.getSize());
        long msgId = aiRepo.insertMessage(convId, "USER", null, null, GenSupport.Jsons.write(ref));
        return Map.of("messageId", msgId);
    }

    /** 上传音频（wav/mp3，≤50MB）→ 异步转写任务。 */
    public Map<String, Object> uploadAudio(long convId, MultipartFile file, Long userId) {
        requireOwner(convId, userId);
        if (file == null || file.isEmpty()) {
            throw new BizException(ErrorCodes.FILE_EMPTY, "请选择要上传的音频");
        }
        String ext = FileService.extOf(file.getOriginalFilename() == null ? "" : file.getOriginalFilename());
        if (!FileService.AUDIO.contains(ext)) {
            throw new BizException(ErrorCodes.FILE_FORMAT_UNSUPPORTED, "仅支持 wav/mp3 音频文件");
        }
        if (file.getSize() > 50 * FileService.MB) {
            throw new BizException(ErrorCodes.FILE_SIZE_EXCEEDED, "音频大小超过限制，请检查后重新上传");
        }
        String key = storage.save(null, "conv" + convId, file);
        Map<String, Object> ref = Map.of("key", key,
                "name", StorageService.sanitize(file.getOriginalFilename()),
                "size", file.getSize(), "audio", true);
        long msgId = aiRepo.insertMessage(convId, "USER", null, null, GenSupport.Jsons.write(ref));
        String hash = ScreeningService.sha256((key + System.currentTimeMillis())
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        long taskId = taskService.create("ASR_TRANSCRIBE", null, null, hash, userId);
        tasks.updateBizRef(taskId, String.valueOf(msgId));
        long replyId = aiRepo.insertMessage(convId, "ASSISTANT", "正在转写，可稍后回来查看结果", taskId, null);
        return Map.of("messageId", msgId, "taskId", taskId, "replyId", replyId);
    }

    // ---- Worker 入口 ----
    public void runOptimize(TaskRow task) {
        String[] refs = task.bizRef() == null ? new String[0] : task.bizRef().split(":");
        long convId = Long.parseLong(refs[0]);
        long userMsgId = Long.parseLong(refs.length > 1 ? refs[1] : "0");
        tasks.setProgress(task.id(), 25, "读取报告");
        byte[] source = resolveSource(convId, userMsgId);
        String original = readParagraphs(source).stream()
                .filter(p -> !p.startsWith("第") && !p.matches("\\d+[\\.、].*") && !p.contains("模板版本"))
                .findFirst().orElse("");
        String instruction = findInstruction(convId, userMsgId);
        tasks.setProgress(task.id(), 55, llm.isMock() ? "AI 修改（演示模型）" : "AI 修改");
        String system = """
                你是报告修改助手。只输出一个 JSON 对象，不要输出任何其他文字或 markdown 代码块，格式：
                {"op":"append_summary|rewrite|append_note","content":"生成的文本"}
                规则：指令含"总结/摘要"→ op=append_summary；含"润色/改写/扩写/优化"→ op=rewrite；
                含"排版/格式"→ op=append_note。op=rewrite 时 content 为 originalText 润色后的完整段落（保留原意）；
                其余 op 时 content 为要追加的新段落。只基于 originalText 与指令，不得引入外部事实。""";
        String json = llm.completeJson("optimize", system,
                "TASK=optimize\ninstruction: " + instruction + "\noriginalText: " + original + "\n");
        JsonNode node;
        try {
            node = om.readTree(json);
        } catch (Exception e) {
            throw new BizException(ErrorCodes.AI_OUTPUT_UNPARSABLE, "修改结果无法解析，请重试");
        }
        String op = node.path("op").asText("append_note");
        String content = node.path("content").asText("");
        tasks.setProgress(task.id(), 80, "保存结果");
        byte[] out = applyEdit(source, op, content);
        String key = storage.saveBytes(null, "conv" + convId,
                "报告-修改后-" + task.id() + ".docx", out);
        Map<String, Object> ref = Map.of("key", key, "name", "报告-修改后.docx", "size", out.length);
        aiRepo.insertMessage(convId, "ASSISTANT",
                "已按指令完成修改，可预览下载。", task.id(), GenSupport.Jsons.write(ref));
        tasks.success(task.id(), GenSupport.Jsons.write(Map.of("fileKey", key)), key);
    }

    public void runTranscribe(TaskRow task) {
        long msgId = Long.parseLong(task.bizRef() == null ? "0" : task.bizRef());
        MessageRow m = aiRepo.findMessage(msgId)
                .orElseThrow(() -> new BizException(ErrorCodes.TASK_NOT_FOUND, "找不到音频消息"));
        Map<String, Object> ref = GenSupport.Jsons.read(m.fileRef());
        String key = String.valueOf(ref.get("key"));
        tasks.setProgress(task.id(), 40, asr.isMock() ? "转写中（演示）" : "转写中");
        byte[] audio = storage.read(key);
        String text = asr.transcribe("asr", audio, String.valueOf(ref.get("name")), null);
        aiRepo.insertMessage(m.conversationId(), "ASSISTANT", text, task.id(), null);
        tasks.success(task.id(), GenSupport.Jsons.write(Map.of("text", text)), null);
    }

    /** 会话内文件下载（鉴权：仅会话创建人；已生成的文件与任务记录保留）。 */
    public byte[] readMessageFile(long messageId, long userId) {
        MessageRow m = aiRepo.findMessage(messageId)
                .orElseThrow(() -> new BizException(ErrorCodes.FILE_NOT_FOUND, "文件不存在或已被删除"));
        requireOwner(m.conversationId(), userId);
        Map<String, Object> ref = GenSupport.Jsons.read(m.fileRef());
        String key = String.valueOf(ref.get("key"));
        if (!storage.exists(key)) {
            throw new BizException(ErrorCodes.FILE_NOT_FOUND, "文件不存在或已被删除");
        }
        return storage.read(key);
    }

    public String messageFileName(long messageId, long userId) {
        MessageRow m = aiRepo.findMessage(messageId)
                .orElseThrow(() -> new BizException(ErrorCodes.FILE_NOT_FOUND, "文件不存在"));
        requireOwner(m.conversationId(), userId);
        return String.valueOf(GenSupport.Jsons.read(m.fileRef()).getOrDefault("name", "file"));
    }

    // ---- helpers ----
    private byte[] resolveSource(long convId, long userMsgId) {
        Long sourceFileId = null;
        for (MessageRow m : aiRepo.listMessages(convId)) {
            if (m.id() == userMsgId) {
                Map<String, Object> ref = GenSupport.Jsons.read(m.fileRef());
                Object sid = ref.get("sourceFileId");
                if (sid != null) {
                    sourceFileId = Long.valueOf(String.valueOf(sid));
                }
            }
        }
        if (sourceFileId != null) {
            return fileService.readFile(sourceFileId);
        }
        String key = lastFileKey(convId);
        if (key == null) {
            throw new BizException(ErrorCodes.STAGE_PREREQ_UNMET, "请先上传报告文件");
        }
        return storage.read(key);
    }

    private String lastFileKey(long convId) {
        String key = null;
        for (MessageRow m : aiRepo.listMessages(convId)) {
            Map<String, Object> ref = GenSupport.Jsons.read(m.fileRef());
            if (ref.containsKey("key") && ref.get("audio") == null) {
                key = String.valueOf(ref.get("key"));
            }
        }
        return key;
    }

    private String findInstruction(long convId, long userMsgId) {
        for (MessageRow m : aiRepo.listMessages(convId)) {
            if (m.id() == userMsgId && m.content() != null) {
                return m.content();
            }
        }
        return "";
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
