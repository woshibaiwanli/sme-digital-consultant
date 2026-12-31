package com.smeconsultant.knowledge;

import com.smeconsultant.repo.CoreRepo;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

/**
 * 知识库接口：文档管理（录入/上传/列表/删除/切块）与检索测试。
 */
@RestController
public class KnowledgeController {

    private final KnowledgeService knowledge;
    private final CoreRepo core;

    public KnowledgeController(KnowledgeService knowledge, CoreRepo core) {
        this.knowledge = knowledge;
        this.core = core;
    }

    @GetMapping("/api/kb/documents")
    public List<?> documents() {
        return knowledge.list();
    }

    public record TextBody(String title, String category, String content) {}

    @PostMapping("/api/kb/documents")
    public Map<String, Object> addText(@RequestBody TextBody body, Authentication auth) {
        Long uid = uid(auth);
        var doc = knowledge.addText(body.title(), body.category(), body.content(), uid);
        return Map.of("id", doc.id(), "title", doc.title(), "chunkCount", doc.chunkCount());
    }

    @PostMapping("/api/kb/documents/upload")
    public Map<String, Object> upload(@RequestParam("file") MultipartFile file,
                                      @RequestParam(value = "title", required = false) String title,
                                      @RequestParam(value = "category", required = false) String category,
                                      Authentication auth) {
        Long uid = uid(auth);
        var doc = knowledge.addFile(file, title, category, uid);
        return Map.of("id", doc.id(), "title", doc.title(), "chunkCount", doc.chunkCount());
    }

    @DeleteMapping("/api/kb/documents/{id}")
    public Map<String, Object> delete(@PathVariable long id, Authentication auth) {
        knowledge.delete(id, uid(auth));
        return Map.of("ok", true);
    }

    @GetMapping("/api/kb/documents/{id}/chunks")
    public List<?> chunks(@PathVariable long id) {
        return knowledge.chunks(id);
    }

    @GetMapping("/api/kb/search")
    public Map<String, Object> search(@RequestParam("q") String q,
                                      @RequestParam(value = "topK", defaultValue = "4") int topK) {
        List<Map<String, Object>> hits = knowledge.search(q, topK);
        return Map.of("query", q, "hits", hits);
    }

    private Long uid(Authentication auth) {
        return core.findUser(auth.getName()).map(u -> u.id()).orElse(null);
    }
}
