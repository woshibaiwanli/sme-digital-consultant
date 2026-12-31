package com.smeconsultant.agent;

import com.smeconsultant.common.BizException;
import com.smeconsultant.common.ErrorCodes;
import com.smeconsultant.common.InMemoryMultipartFile;
import com.smeconsultant.common.Json;
import com.smeconsultant.infra.StorageService;
import com.smeconsultant.repo.AiRepo;
import com.smeconsultant.repo.Rows.ConversationRow;
import com.smeconsultant.repo.Rows.MessageRow;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 会话附件：用户上传到对话里的原始文件（初筛表、评测表、政策文档、报告、音频等）。
 * 统一存本地存储并写一条 USER 消息（file_ref 保存引用），由智能体工具按 attachmentId 取用。
 * 附件 id 即对应消息 id（对外称 attachmentId）。
 */
@Service
public class AgentAttachmentService {

    public static final Set<String> ALLOWED = Set.of(
            "doc", "docx", "xlsx", "pdf", "ppt", "pptx", "txt", "md", "wav", "mp3");
    public static final Set<String> AUDIO = Set.of("wav", "mp3");
    public static final long MAX_BYTES = 50L * 1024 * 1024;

    private static final int CONTEXT_LIMIT = 8;

    private final AiRepo aiRepo;
    private final StorageService storage;

    public AgentAttachmentService(AiRepo aiRepo, StorageService storage) {
        this.aiRepo = aiRepo;
        this.storage = storage;
    }

    /** 解析后的附件（含内容字节，供工具转交既有业务服务做二次校验）。 */
    public record Attachment(long id, long conversationId, String name, String ext, String mime,
                             long size, byte[] bytes) {
        public InMemoryMultipartFile multipart() {
            return new InMemoryMultipartFile("file", name, mime, bytes);
        }
    }

    public record AttachmentMeta(long id, String name, String ext, long size) {}

    // ---------------------------------------------------------------- upload

    public Map<String, Object> upload(long convId, MultipartFile file, Long userId) {
        requireOwner(convId, userId);
        if (file == null || file.isEmpty()) {
            throw new BizException(ErrorCodes.FILE_EMPTY, "请选择要上传的文件");
        }
        String original = file.getOriginalFilename() == null ? "file" : file.getOriginalFilename();
        String safeName = StorageService.sanitize(original);
        String ext = extOf(safeName);
        if (!ALLOWED.contains(ext)) {
            throw new BizException(ErrorCodes.FILE_FORMAT_UNSUPPORTED,
                    "文件格式不支持，请重新上传（支持 doc/docx/xlsx/pdf/ppt/pptx/txt/md/wav/mp3）");
        }
        if (file.getSize() > MAX_BYTES) {
            throw new BizException(ErrorCodes.FILE_SIZE_EXCEEDED,
                    "文件大小超过限制（单个不超过 50MB），请检查后重新上传");
        }
        String key = storage.save(null, "conv" + convId, file);
        Map<String, Object> ref = new LinkedHashMap<>();
        ref.put("key", key);
        ref.put("name", safeName);
        ref.put("size", file.getSize());
        ref.put("ext", ext);
        ref.put("audio", AUDIO.contains(ext));
        long msgId = aiRepo.insertMessage(convId, "USER", null, null, Json.write(ref));
        aiRepo.log(userId, "AGENT_UPLOAD", "ai_message", String.valueOf(msgId),
                "{\"conversationId\":%d,\"name\":\"%s\",\"size\":%d}".formatted(convId, safeName, file.getSize()));

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("messageId", msgId);
        out.put("attachmentId", msgId);
        out.put("name", safeName);
        out.put("ext", ext);
        out.put("size", file.getSize());
        return out;
    }

    // ---------------------------------------------------------------- read / resolve

    /** 会话内全部附件（按上传顺序）。 */
    public List<AttachmentMeta> list(long conversationId) {
        List<AttachmentMeta> out = new ArrayList<>();
        for (MessageRow m : aiRepo.listMessages(conversationId)) {
            Map<String, Object> ref = Json.readMap(m.fileRef());
            Object key = ref.get("key");
            if (key == null) continue;
            String name = String.valueOf(ref.getOrDefault("name", "file"));
            out.add(new AttachmentMeta(m.id(), name, extOfName(name), toLong(ref.get("size"))));
        }
        return out;
    }

    /**
     * 取附件内容。attachmentId 为空时取会话里最近上传的一个附件
     * （用户说“处理这份文件”“帮我润色报告”而未指明是哪份时的默认行为）。
     */
    public Attachment resolve(long conversationId, Long attachmentId, Long userId) {
        requireOwner(conversationId, userId);
        if (attachmentId != null) {
            MessageRow m = aiRepo.findMessage(attachmentId)
                    .orElseThrow(() -> new BizException(ErrorCodes.FILE_NOT_FOUND, "附件不存在（attachmentId=" + attachmentId + "）"));
            if (m.conversationId() != conversationId) {
                throw new BizException(ErrorCodes.AUTH_NO_PERMISSION, "该附件不属于当前对话");
            }
            return toAttachment(m);
        }
        List<MessageRow> all = aiRepo.listMessages(conversationId);
        for (int i = all.size() - 1; i >= 0; i--) {
            Map<String, Object> ref = Json.readMap(all.get(i).fileRef());
            if (ref.get("key") != null) {
                return toAttachment(all.get(i));
            }
        }
        throw new BizException(ErrorCodes.STAGE_PREREQ_UNMET,
                "当前对话还没有上传附件，请先点击输入框左侧附件按钮上传文件");
    }

    /** 按消息 id 读取附件（供下载接口使用，校验会话归属）。 */
    public Attachment resolveMessage(long messageId, long userId) {
        MessageRow m = aiRepo.findMessage(messageId)
                .orElseThrow(() -> new BizException(ErrorCodes.FILE_NOT_FOUND, "文件不存在或已被删除"));
        requireOwner(m.conversationId(), userId);
        return toAttachment(m);
    }

    private Attachment toAttachment(MessageRow m) {
        Map<String, Object> ref = Json.readMap(m.fileRef());
        Object key = ref.get("key");
        if (key == null) {
            throw new BizException(ErrorCodes.FILE_NOT_FOUND, "该消息不含文件附件");
        }
        String storageKey = String.valueOf(key);
        if (!storage.exists(storageKey)) {
            throw new BizException(ErrorCodes.FILE_NOT_FOUND, "附件文件不存在，请重新上传");
        }
        String name = String.valueOf(ref.getOrDefault("name", "file"));
        byte[] bytes = storage.read(storageKey);
        String mime = ref.get("mime") == null ? null : String.valueOf(ref.get("mime"));
        return new Attachment(m.id(), m.conversationId(), name, extOfName(name), mime, bytes.length, bytes);
    }

    /**
     * 给智能体提示词的附件清单（最近若干条）：
     * {@code - #12 初筛调研表.docx（docx，23 KB）}
     */
    public String contextText(long conversationId, Long excludeMessageId) {
        List<AttachmentMeta> all = list(conversationId);
        if (all.isEmpty()) {
            return "(无)";
        }
        List<String> lines = new ArrayList<>();
        int from = Math.max(0, all.size() - CONTEXT_LIMIT);
        for (int i = from; i < all.size(); i++) {
            AttachmentMeta a = all.get(i);
            if (excludeMessageId != null && a.id() == excludeMessageId) continue;
            lines.add("- #" + a.id() + " " + a.name() + "（" + a.ext() + "，" + humanSize(a.size()) + "）");
        }
        return lines.isEmpty() ? "(无)" : String.join("\n", lines);
    }

    // ---------------------------------------------------------------- helpers

    private void requireOwner(long convId, Long userId) {
        ConversationRow c = aiRepo.findConversation(convId)
                .orElseThrow(() -> new BizException(ErrorCodes.TASK_NOT_FOUND, "会话不存在或已删除"));
        if (userId == null || c.ownerId() == null || !c.ownerId().equals(userId)) {
            throw new BizException(ErrorCodes.AUTH_NO_PERMISSION, "会话仅创建人可见");
        }
    }

    public static String extOf(String name) {
        int i = name.lastIndexOf('.');
        if (i < 0 || i == name.length() - 1) return "";
        return name.substring(i + 1).toLowerCase(Locale.ROOT);
    }

    private static String extOfName(String name) {
        return extOf(name == null ? "" : name);
    }

    private static long toLong(Object o) {
        if (o instanceof Number n) return n.longValue();
        try {
            return o == null ? 0 : Long.parseLong(String.valueOf(o));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    public static String humanSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format("%.1f KB", bytes / 1024.0);
        return String.format("%.1f MB", bytes / 1024.0 / 1024.0);
    }

    /** 供调试：确认 fileRef JSON 可被解析（签名保持稳定）。 */
    public static JsonNode parseRef(String json) {
        return Json.readTree(json);
    }
}
