package com.smeconsultant.agent;

import com.smeconsultant.common.BizException;
import com.smeconsultant.common.ErrorCodes;
import com.smeconsultant.infra.StorageService;
import com.smeconsultant.repo.AgentRepo;
import com.smeconsultant.repo.AiRepo;
import com.smeconsultant.repo.Rows.AgentArtifactRow;
import com.smeconsultant.repo.Rows.ConversationRow;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 智能体会话内产物（如报告润色后的 docx）：独立存储、可鉴权下载、关联到发起它的
 * 会话与运行（run），前端在对应助手消息下展示下载入口。
 */
@Service
public class AgentArtifactService {

    private final AgentRepo agentRepo;
    private final AiRepo aiRepo;
    private final StorageService storage;

    public AgentArtifactService(AgentRepo agentRepo, AiRepo aiRepo, StorageService storage) {
        this.agentRepo = agentRepo;
        this.aiRepo = aiRepo;
        this.storage = storage;
    }

    public record Artifact(long id, long conversationId, long runId, String name, String mime,
                           long sizeBytes, byte[] bytes) {}

    public AgentArtifactRow save(long conversationId, Long runId, Long userId, String name,
                                 String mime, byte[] bytes) {
        String key = storage.saveBytes(null, "conv" + conversationId, name, bytes);
        long id = agentRepo.insertArtifact(conversationId, runId, userId, name, mime, bytes.length, key);
        return agentRepo.findArtifact(id).orElseThrow();
    }

    /** 读取产物（校验会话归属）。 */
    public Artifact read(long artifactId, long userId) {
        AgentArtifactRow row = agentRepo.findArtifact(artifactId)
                .orElseThrow(() -> new BizException(ErrorCodes.FILE_NOT_FOUND, "文件不存在或已被删除"));
        ConversationRow conv = aiRepo.findConversation(row.conversationId())
                .orElseThrow(() -> new BizException(ErrorCodes.FILE_NOT_FOUND, "文件不存在或已被删除"));
        if (conv.ownerId() == null || conv.ownerId() != userId) {
            throw new BizException(ErrorCodes.AUTH_NO_PERMISSION, "无关权限访问该文件");
        }
        if (!storage.exists(row.storageKey())) {
            throw new BizException(ErrorCodes.FILE_NOT_FOUND, "文件不存在或已被删除");
        }
        return new Artifact(row.id(), row.conversationId(), row.runId() == null ? 0 : row.runId(),
                row.name(), row.mime(), row.sizeBytes() == null ? 0 : row.sizeBytes(),
                storage.read(row.storageKey()));
    }

    public List<Map<String, Object>> listByRun(long runId) {
        return agentRepo.listArtifactsByRun(runId).stream().map(this::toView).toList();
    }

    private Map<String, Object> toView(AgentArtifactRow a) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", a.id());
        m.put("name", a.name());
        m.put("mime", a.mime());
        m.put("sizeBytes", a.sizeBytes());
        m.put("createdAt", a.createdAt());
        return m;
    }
}
