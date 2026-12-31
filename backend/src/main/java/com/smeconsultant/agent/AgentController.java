package com.smeconsultant.agent;

import com.smeconsultant.common.BizException;
import com.smeconsultant.common.ErrorCodes;
import com.smeconsultant.repo.CoreRepo;
import com.smeconsultant.repo.Rows.ConversationRow;
import com.smeconsultant.workflow.FileService;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/**
 * 统一 Agent 接口（唯一业务入口）：会话 / 消息 / 附件 / 运行轨迹 / 后台任务 / 文件下载 / 工具清单。
 * 所有业务操作都通过对话由智能体调用工具完成，不再提供独立的看板、企业、知识库等页面级接口。
 */
@RestController
public class AgentController {

    private final AgentConversationService conversations;
    private final AgentArtifactService artifactService;
    private final ToolRegistry tools;
    private final FileService fileService;
    private final CoreRepo core;

    public AgentController(AgentConversationService conversations, AgentArtifactService artifactService,
                           ToolRegistry tools, FileService fileService, CoreRepo core) {
        this.conversations = conversations;
        this.artifactService = artifactService;
        this.tools = tools;
        this.fileService = fileService;
        this.core = core;
    }

    // ---------------------------------------------------------------- 会话

    public record ConvBody(Long enterpriseProjectId, String title) {}

    @PostMapping("/api/agent/conversations")
    public Map<String, Object> createConv(@RequestBody(required = false) ConvBody body, Authentication auth) {
        long id = conversations.createConversation(
                body == null ? null : body.enterpriseProjectId(), uid(auth),
                body == null ? null : body.title());
        return Map.of("id", id);
    }

    @GetMapping("/api/agent/conversations")
    public List<ConversationRow> listConvs(Authentication auth) {
        return conversations.listConversations(uid(auth));
    }

    @DeleteMapping("/api/agent/conversations/{id}")
    public Map<String, Object> deleteConv(@PathVariable long id, Authentication auth) {
        conversations.deleteConversation(id, uid(auth));
        return Map.of("ok", true);
    }

    // ---------------------------------------------------------------- 消息

    public record MsgBody(String content) {}

    @PostMapping("/api/agent/conversations/{id}/messages")
    public Map<String, Object> postMessage(@PathVariable long id, @RequestBody MsgBody body, Authentication auth) {
        return conversations.postMessage(id, uid(auth), body == null ? null : body.content());
    }

    @GetMapping("/api/agent/conversations/{id}/messages")
    public List<Map<String, Object>> messages(@PathVariable long id, Authentication auth) {
        return conversations.messages(id, uid(auth));
    }

    /** 上传附件到当前对话（doc/docx/xlsx/pdf/ppt/pptx/txt/md/wav/mp3，单个 ≤50MB）。 */
    @PostMapping("/api/agent/conversations/{id}/attachments")
    public Map<String, Object> uploadAttachment(@PathVariable long id,
                                                @RequestParam("file") MultipartFile file,
                                                Authentication auth) {
        return conversations.uploadAttachment(id, file, uid(auth));
    }

    /** 下载对话中上传的附件（仅会话创建人）。 */
    @GetMapping("/api/agent/messages/{messageId}/file")
    public ResponseEntity<ByteArrayResource> messageFile(@PathVariable long messageId, Authentication auth) {
        var att = conversations.readMessageFile(messageId, uid(auth));
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, attachmentHeader(att.name()))
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(new ByteArrayResource(att.bytes()));
    }

    // ---------------------------------------------------------------- 运行轨迹 / 工具

    @GetMapping("/api/agent/runs/{id}")
    public Map<String, Object> run(@PathVariable long id, Authentication auth) {
        return conversations.runTrace(id, uid(auth));
    }

    @GetMapping("/api/agent/runs/by-task/{taskId}")
    public Map<String, Object> runByTask(@PathVariable long taskId, Authentication auth) {
        return conversations.runTraceByTask(taskId, uid(auth));
    }

    @GetMapping("/api/agent/tools")
    public List<Map<String, String>> tools() {
        return tools.listForUi();
    }

    // ---------------------------------------------------------------- 任务

    @GetMapping("/api/agent/tasks/{id}")
    public Map<String, Object> task(@PathVariable long id, Authentication auth) {
        return conversations.task(id, uid(auth));
    }

    @PostMapping("/api/agent/tasks/{id}/retry")
    public Map<String, Object> retryTask(@PathVariable long id, Authentication auth) {
        long newId = conversations.retryTask(id, uid(auth));
        return Map.of("taskId", newId);
    }

    // ---------------------------------------------------------------- 产物 / 企业文件

    /** 下载智能体产物（报告改写稿等，仅会话创建人）。 */
    @GetMapping("/api/agent/artifacts/{id}/download")
    public ResponseEntity<ByteArrayResource> artifact(@PathVariable long id, Authentication auth) {
        var a = artifactService.read(id, uid(auth));
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, attachmentHeader(a.name()))
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(new ByteArrayResource(a.bytes()));
    }

    /** 预览智能体产物（docx 由前端渲染）。 */
    @GetMapping("/api/agent/artifacts/{id}/preview")
    public ResponseEntity<ByteArrayResource> artifactPreview(@PathVariable long id, Authentication auth) {
        var a = artifactService.read(id, uid(auth));
        MediaType mt = (a.mime() == null || a.mime().isBlank())
                ? MediaType.APPLICATION_OCTET_STREAM : MediaType.parseMediaType(a.mime());
        return ResponseEntity.ok().contentType(mt).body(new ByteArrayResource(a.bytes()));
    }

    /** 下载企业-项目的环节文件（报告/方案/申报书/附件等）。 */
    @GetMapping("/api/agent/files/{fileId}/download")
    public ResponseEntity<ByteArrayResource> stageFileDownload(@PathVariable long fileId) {
        byte[] bytes = fileService.readFile(fileId);
        var f = fileService.getFile(fileId);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, attachmentHeader(f.fileName()))
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(new ByteArrayResource(bytes));
    }

    /** 预览企业-项目的环节文件（docx 由前端渲染）。 */
    @GetMapping("/api/agent/files/{fileId}/preview")
    public ResponseEntity<ByteArrayResource> stageFilePreview(@PathVariable long fileId) {
        byte[] bytes = fileService.readFile(fileId);
        var f = fileService.getFile(fileId);
        MediaType mt = (f.mime() == null || f.mime().isBlank())
                ? MediaType.APPLICATION_OCTET_STREAM : MediaType.parseMediaType(f.mime());
        return ResponseEntity.ok().contentType(mt).body(new ByteArrayResource(bytes));
    }

    // ---------------------------------------------------------------- helpers

    private long uid(Authentication auth) {
        return core.findUser(auth.getName())
                .orElseThrow(() -> new BizException(ErrorCodes.AUTH_UNAUTHENTICATED, "登录已过期，请重新登录"))
                .id();
    }

    private static String attachmentHeader(String name) {
        String encoded = URLEncoder.encode(name == null ? "file" : name, StandardCharsets.UTF_8)
                .replace("+", "%20");
        return "attachment; filename*=UTF-8''" + encoded;
    }
}
