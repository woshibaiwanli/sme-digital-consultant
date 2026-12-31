package com.smeconsultant.repo;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

import static com.smeconsultant.repo.Rows.KbChunkHit;
import static com.smeconsultant.repo.Rows.KbChunkRow;
import static com.smeconsultant.repo.Rows.KbDocumentRow;

/**
 * 知识库数据访问（kb_document / kb_chunk）。
 */
@Repository
public class KbRepo {

    private final JdbcClient jdbc;
    private final NamedParameterJdbcTemplate np;

    public KbRepo(JdbcClient jdbc, NamedParameterJdbcTemplate np) {
        this.jdbc = jdbc;
        this.np = np;
    }

    private static final String DOC_COLS = """
            id, title, category, source, file_name AS fileName, mime, size_bytes AS sizeBytes,
            storage_key AS storageKey, status, chunk_count AS chunkCount,
            created_by AS createdBy, created_at AS createdAt
            """;

    public long insertDocument(String title, String category, String source, String fileName,
                               String mime, long sizeBytes, String storageKey, Long userId) {
        var ps = new MapSqlParameterSource()
                .addValue("title", title).addValue("category", category).addValue("source", source)
                .addValue("fileName", fileName).addValue("mime", mime).addValue("size", sizeBytes)
                .addValue("key", storageKey).addValue("userId", userId);
        return KeyGen.insert(np, """
                INSERT INTO kb_document (title, category, source, file_name, mime, size_bytes, storage_key, created_by)
                VALUES (:title, :category, :source, :fileName, :mime, :size, :key, :userId)
                """, ps);
    }

    public void insertChunk(long documentId, int seq, String content) {
        np.update("INSERT INTO kb_chunk (document_id, seq, content, char_count) VALUES (:docId, :seq, :content, :len)",
                new MapSqlParameterSource().addValue("docId", documentId).addValue("seq", seq)
                        .addValue("content", content).addValue("len", content.length()));
    }

    public void updateChunkCount(long documentId, int chunkCount) {
        jdbc.sql("UPDATE kb_document SET chunk_count = ? WHERE id = ?")
                .param(chunkCount).param(documentId).update();
    }

    public List<KbDocumentRow> listDocuments() {
        return jdbc.sql("SELECT " + DOC_COLS + " FROM kb_document ORDER BY id DESC")
                .query(KbDocumentRow.class).list();
    }

    public Optional<KbDocumentRow> findDocument(long id) {
        return jdbc.sql("SELECT " + DOC_COLS + " FROM kb_document WHERE id = ?")
                .param(id).query(KbDocumentRow.class).optional();
    }

    public long countDocuments() {
        Long n = jdbc.sql("SELECT COUNT(*) FROM kb_document").query(Long.class).single();
        return n == null ? 0 : n;
    }

    public void deleteDocument(long id) {
        jdbc.sql("DELETE FROM kb_chunk WHERE document_id = ?").param(id).update();
        jdbc.sql("DELETE FROM kb_document WHERE id = ?").param(id).update();
    }

    public List<KbChunkRow> listChunks(long documentId) {
        return jdbc.sql("""
                SELECT id, document_id AS documentId, seq, content, char_count AS charCount
                FROM kb_chunk WHERE document_id = ? ORDER BY seq
                """).param(documentId).query(KbChunkRow.class).list();
    }

    /** 全量取回切块 + 文档元信息（检索在 Java 内做 BM25 打分；演示规模足够，后续可替换为向量检索）。 */
    public List<KbChunkHit> allChunks() {
        return jdbc.sql("""
                SELECT c.id AS chunkId, c.document_id AS documentId, d.title, d.category,
                       c.seq, c.content
                FROM kb_chunk c JOIN kb_document d ON d.id = c.document_id
                ORDER BY c.document_id, c.seq
                """).query(KbChunkHit.class).list();
    }
}
