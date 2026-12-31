package com.smeconsultant.knowledge;

import com.smeconsultant.common.BizException;
import com.smeconsultant.common.ErrorCodes;
import com.smeconsultant.infra.StorageService;
import com.smeconsultant.infra.doc.DocxReader;
import com.smeconsultant.repo.KbRepo;
import com.smeconsultant.repo.Rows.KbChunkRow;
import com.smeconsultant.repo.Rows.KbDocumentRow;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 知识库：文档入库（文本/文件）→ 切块持久化 → BM25 检索。
 * 全部数据落库（kb_document / kb_chunk），重启不丢失，供智能体 kb_search 工具与页面检索使用。
 */
@Service
public class KnowledgeService {

    public static final int CHUNK_MAX_CHARS = 400;
    public static final int CHUNK_OVERLAP = 60;
    private static final Set<String> FILE_EXTS = Set.of("txt", "md", "docx");
    private static final long MAX_FILE_BYTES = 10L * 1024 * 1024;

    private final KbRepo kbRepo;
    private final StorageService storage;
    private final DocxReader docxReader;

    public KnowledgeService(KbRepo kbRepo, StorageService storage, DocxReader docxReader) {
        this.kbRepo = kbRepo;
        this.storage = storage;
        this.docxReader = docxReader;
    }

    /** 手动录入文本入库。 */
    public KbDocumentRow addText(String title, String category, String content, Long userId) {
        String t = requireTitle(title);
        if (content == null || content.isBlank()) {
            throw new BizException(ErrorCodes.FILE_EMPTY, "知识内容不能为空");
        }
        return ingest(t, normalizeCategory(category), content, "TEXT", null, "text/plain",
                content.getBytes(StandardCharsets.UTF_8).length, null, userId);
    }

    /** 上传文件入库（txt / md / docx，≤10MB）。 */
    public KbDocumentRow addFile(MultipartFile file, String title, String category, Long userId) {
        if (file == null || file.isEmpty()) {
            throw new BizException(ErrorCodes.FILE_EMPTY, "请选择要上传的文件");
        }
        String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename();
        int dot = name.lastIndexOf('.');
        String ext = dot < 0 ? "" : name.substring(dot + 1).toLowerCase();
        if (!FILE_EXTS.contains(ext)) {
            throw new BizException(ErrorCodes.FILE_FORMAT_UNSUPPORTED,
                    "知识库仅支持 txt / md / docx 文件，请重新上传");
        }
        if (file.getSize() > MAX_FILE_BYTES) {
            throw new BizException(ErrorCodes.FILE_SIZE_EXCEEDED, "文件大小超过限制（≤10MB），请检查后重新上传");
        }
        String text;
        try {
            byte[] bytes = file.getBytes();
            text = "docx".equals(ext)
                    ? String.join("\n", docxReader.paragraphs(bytes))
                    : new String(bytes, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new BizException(ErrorCodes.FILE_PARSE_FAILED, "文件内容读取失败，请确认文件格式");
        }
        if (text == null || text.isBlank()) {
            throw new BizException(ErrorCodes.FILE_EMPTY, "文件内容为空，无法入库");
        }
        String resolvedTitle = (title == null || title.isBlank())
                ? name.replaceAll("\\.[^.]+$", "") : title.trim();
        String key;
        try {
            key = storage.save(null, "kb", file);
        } catch (Exception e) {
            key = null; // 存储失败不影响入库（内容已抽取）
        }
        return ingest(requireTitle(resolvedTitle), normalizeCategory(category), text, "FILE",
                StorageService.sanitize(name), file.getContentType(), file.getSize(), key, userId);
    }

    private KbDocumentRow ingest(String title, String category, String content, String source,
                                 String fileName, String mime, long sizeBytes, String storageKey,
                                 Long userId) {
        List<String> chunks = TextChunker.chunk(content, CHUNK_MAX_CHARS, CHUNK_OVERLAP);
        if (chunks.isEmpty()) {
            throw new BizException(ErrorCodes.FILE_EMPTY, "内容为空，无法切块入库");
        }
        long docId = kbRepo.insertDocument(title, category, source, fileName, mime, sizeBytes, storageKey, userId);
        int seq = 1;
        for (String c : chunks) {
            kbRepo.insertChunk(docId, seq++, c);
        }
        kbRepo.updateChunkCount(docId, chunks.size());
        return kbRepo.findDocument(docId).orElseThrow();
    }

    public List<KbDocumentRow> list() {
        return kbRepo.listDocuments();
    }

    public List<KbChunkRow> chunks(long docId) {
        kbRepo.findDocument(docId)
                .orElseThrow(() -> new BizException(ErrorCodes.TASK_NOT_FOUND, "知识文档不存在或已删除"));
        return kbRepo.listChunks(docId);
    }

    public void delete(long docId, Long userId) {
        KbDocumentRow doc = kbRepo.findDocument(docId)
                .orElseThrow(() -> new BizException(ErrorCodes.TASK_NOT_FOUND, "知识文档不存在或已删除"));
        if (doc.storageKey() != null && !doc.storageKey().isBlank()) {
            storage.delete(doc.storageKey());
        }
        kbRepo.deleteDocument(docId);
    }

    /** 检索：返回带分数的命中片段（落库的切块 → BM25 打分）。 */
    public List<Map<String, Object>> search(String query, int topK) {
        String q = query == null ? "" : query.trim();
        if (q.isEmpty()) {
            return List.of();
        }
        int k = Math.max(1, Math.min(topK, 20));
        List<KnowledgeRetriever.Candidate> candidates = kbRepo.allChunks().stream()
                .map(c -> new KnowledgeRetriever.Candidate(c.chunkId(), c.documentId(), c.title(),
                        c.category(), c.seq() == null ? 0 : c.seq(), c.content()))
                .toList();
        List<KnowledgeRetriever.Scored> scored = KnowledgeRetriever.rank(candidates, q, k);
        List<Map<String, Object>> out = new java.util.ArrayList<>();
        for (KnowledgeRetriever.Scored s : scored) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("chunkId", s.candidate().chunkId());
            m.put("documentId", s.candidate().documentId());
            m.put("title", s.candidate().title());
            m.put("category", s.candidate().category());
            m.put("seq", s.candidate().seq());
            m.put("score", Math.round(s.score() * 10000.0) / 10000.0);
            m.put("snippet", s.snippet());
            out.add(m);
        }
        return out;
    }

    public long count() {
        return kbRepo.countDocuments();
    }

    private String requireTitle(String title) {
        if (title == null || title.isBlank()) {
            throw new BizException(ErrorCodes.INTERNAL_ERROR, "知识文档标题不能为空");
        }
        String t = title.trim();
        return t.length() > 180 ? t.substring(0, 180) : t;
    }

    private String normalizeCategory(String category) {
        if (category == null || category.isBlank()) {
            return "通用";
        }
        String c = category.trim();
        return c.length() > 40 ? c.substring(0, 40) : c;
    }
}
