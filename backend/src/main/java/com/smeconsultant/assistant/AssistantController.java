package com.smeconsultant.assistant;

import com.smeconsultant.repo.AiRepo;
import com.smeconsultant.repo.CoreRepo;
import com.smeconsultant.repo.Rows.ConversationRow;
import com.smeconsultant.assistant.AssistantService;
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
 * AI 助手：会话（持久化、仅创建人可见）+ 报告修改 + 语音转文字。
 */
@RestController
public class AssistantController {

    private final AssistantService assistant;
    private final CoreRepo core;

    public AssistantController(AssistantService assistant, CoreRepo core) {
        this.assistant = assistant;
        this.core = core;
    }

    public record ConvBody(Long enterpriseProjectId, String title) {}

    @PostMapping("/api/ai/conversations")
    public Map<String, Object> createConv(@RequestBody(required = false) ConvBody body,
                                          Authentication auth) throws Exception {
        var user = core.findUser(auth.getName()).orElseThrow();
        long id = assistant.createConversation(
                body == null ? null : body.enterpriseProjectId(), user.id(),
                body == null ? null : body.title());
        return Map.of("id", id);
    }

    @GetMapping("/api/ai/conversations")
    public List<ConversationRow> listConvs(Authentication auth) throws Exception {
        var user = core.findUser(auth.getName()).orElseThrow();
        return assistant.listConversations(user.id());
    }

    @DeleteMapping("/api/ai/conversations/{id}")
    public Map<String, Object> deleteConv(@PathVariable long id, Authentication auth) throws Exception {
        var user = core.findUser(auth.getName()).orElseThrow();
        assistant.deleteConversation(id, user.id());
        return Map.of("ok", true);
    }

    public record MsgBody(String content, Long sourceFileId) {}

    @PostMapping("/api/ai/conversations/{id}/messages")
    public Map<String, Object> postMessage(@PathVariable long id, @RequestBody MsgBody body,
                                           Authentication auth) throws Exception {
        var user = core.findUser(auth.getName()).orElseThrow();
        return assistant.postMessage(id, user.id(), body.content(), body.sourceFileId());
    }

    @GetMapping("/api/ai/conversations/{id}/messages")
    public List<Map<String, Object>> messages(@PathVariable long id, Authentication auth) throws Exception {
        var user = core.findUser(auth.getName()).orElseThrow();
        return assistant.messages(id, user.id());
    }

    @PostMapping("/api/ai/conversations/{id}/report")
    public Map<String, Object> uploadReport(@PathVariable long id,
                                            @RequestParam("file") MultipartFile file,
                                            Authentication auth) throws Exception {
        var user = core.findUser(auth.getName()).orElseThrow();
        return assistant.uploadReport(id, file, user.id());
    }

    @PostMapping("/api/ai/conversations/{id}/audio")
    public Map<String, Object> uploadAudio(@PathVariable long id,
                                           @RequestParam("file") MultipartFile file,
                                           Authentication auth) throws Exception {
        var user = core.findUser(auth.getName()).orElseThrow();
        return assistant.uploadAudio(id, file, user.id());
    }

    /** 会话内文件下载（仅会话创建人）。 */
    @GetMapping("/api/ai/messages/{messageId}/file")
    public ResponseEntity<ByteArrayResource> messageFile(@PathVariable long messageId,
                                                         Authentication auth) throws Exception {
        var user = core.findUser(auth.getName()).orElseThrow();
        byte[] bytes = assistant.readMessageFile(messageId, user.id());
        String name = assistant.messageFileName(messageId, user.id());
        String encoded = URLEncoder.encode(name, StandardCharsets.UTF_8).replace("+", "%20");
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + encoded)
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(new ByteArrayResource(bytes));
    }
}
