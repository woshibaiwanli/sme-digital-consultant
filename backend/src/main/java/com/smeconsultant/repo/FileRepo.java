package com.smeconsultant.repo;

import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static com.smeconsultant.repo.Rows.StageFileRow;

@Repository
public class FileRepo {

    private final JdbcClient jdbc;
    private final NamedParameterJdbcTemplate np;

    public FileRepo(JdbcClient jdbc, NamedParameterJdbcTemplate np) {
        this.jdbc = jdbc;
        this.np = np;
    }

    public int nextVersionNo(long epId, String stage, String kind) {
        Integer max = jdbc.sql("SELECT COALESCE(MAX(version_no),0) FROM stage_file WHERE enterprise_project_id=? AND stage=? AND kind=?")
                .param(epId).param(stage).param(kind).query(Integer.class).single();
        return (max == null ? 0 : max) + 1;
    }

    public long insert(long epId, String stage, String kind, String source, String fileName,
                       String mime, long size, String storageKey, Long userId, boolean participates) {
        int v = nextVersionNo(epId, stage, kind);
        var params = new org.springframework.jdbc.core.namedparam.MapSqlParameterSource()
                .addValue("epId", epId).addValue("stage", stage).addValue("kind", kind)
                .addValue("source", source).addValue("fileName", fileName).addValue("mime", mime)
                .addValue("size", size).addValue("storageKey", storageKey).addValue("versionNo", v)
                .addValue("participates", participates).addValue("userId", userId);
        return KeyGen.insert(np, """
                INSERT INTO stage_file (enterprise_project_id, stage, kind, source, file_name, mime,
                  size_bytes, storage_key, version_no, participates_in_status, uploaded_by)
                VALUES (:epId, :stage, :kind, :source, :fileName, :mime,
                  :size, :storageKey, :versionNo, :participates, :userId)
                """, params);
    }

    /** 查询某环节某类的全部有效文件（含是否当前版本标记）。 */
    public List<StageFileRow> listByStage(long epId, String stage, String kind) {
        String kindCond = kind == null ? "" : " AND kind = :kind ";
        String sql = """
                SELECT f.id, f.enterprise_project_id AS enterpriseProjectId, f.stage, f.kind, f.source,
                       f.file_name AS fileName, f.mime, f.size_bytes AS sizeBytes, f.storage_key AS storageKey,
                       f.version_no AS versionNo, f.effective_at AS effectiveAt,
                       f.file_missing AS fileMissing, f.participates_in_status AS participatesInStatus,
                       f.missing_reason AS missingReason,
                       (f.id = c.id) AS current
                FROM stage_file f
                LEFT JOIN v_current_stage_file c
                       ON c.enterprise_project_id = f.enterprise_project_id
                      AND c.stage = f.stage AND c.kind = f.kind
                WHERE f.enterprise_project_id = :ep AND f.stage = :stage
                """ + kindCond + " ORDER BY f.effective_at DESC, f.version_no DESC";
        var spec = jdbc.sql(sql).param("ep", epId).param("stage", stage);
        if (kind != null) spec = spec.param("kind", kind);
        return spec.query((rs, i) -> new StageFileRow(
                rs.getLong("id"), rs.getLong("enterpriseProjectId"), rs.getString("stage"),
                rs.getString("kind"), rs.getString("source"), rs.getString("fileName"),
                rs.getString("mime"), rs.getLong("sizeBytes"), rs.getString("storageKey"),
                rs.getInt("versionNo"), rs.getTimestamp("effectiveAt") == null ? null : rs.getTimestamp("effectiveAt").toLocalDateTime(),
                rs.getBoolean("fileMissing"), rs.getBoolean("participatesInStatus"), rs.getString("missingReason")
        )).list();
    }

    public Optional<StageFileRow> getFile(long fileId) {
        return jdbc.sql("""
                SELECT id, enterprise_project_id AS enterpriseProjectId, stage, kind, source,
                       file_name AS fileName, mime, size_bytes AS sizeBytes, storage_key AS storageKey,
                       version_no AS versionNo, effective_at AS effectiveAt,
                       file_missing AS fileMissing, participates_in_status AS participatesInStatus,
                       missing_reason AS missingReason
                FROM stage_file WHERE id = ?
                """).param(fileId).query(StageFileRow.class).optional();
    }

    public Optional<StageFileRow> current(long epId, String stage, String kind) {
        return jdbc.sql("""
                SELECT id, enterprise_project_id AS enterpriseProjectId, stage, kind, source,
                       file_name AS fileName, mime, size_bytes AS sizeBytes, storage_key AS storageKey,
                       version_no AS versionNo, effective_at AS effectiveAt,
                       file_missing AS fileMissing, participates_in_status AS participatesInStatus,
                       missing_reason AS missingReason
                FROM v_current_stage_file WHERE enterprise_project_id = ? AND stage = ? AND kind = ?
                """).param(epId).param(stage).param(kind).query(StageFileRow.class).optional();
    }

    public boolean hasCurrent(long epId, String stage, String kind) {
        Long n = jdbc.sql("SELECT COUNT(*) FROM v_current_stage_file WHERE enterprise_project_id=? AND stage=? AND kind=?")
                .param(epId).param(stage).param(kind).query(Long.class).single();
        return n != null && n > 0;
    }

    public boolean hasCurrentAnyKind(long epId, String stage) {
        Long n = jdbc.sql("SELECT COUNT(*) FROM v_current_stage_file WHERE enterprise_project_id=? AND stage=?")
                .param(epId).param(stage).query(Long.class).single();
        return n != null && n > 0;
    }

    public long deleteFile(long fileId) {
        StageFileRow f = getFile(fileId).orElseThrow();
        jdbc.sql("DELETE FROM stage_file WHERE id = ?").param(fileId).update();
        return f.sizeBytes();
    }

    public List<Map<String, Object>> listAllForEp(long epId) {
        return jdbc.sql("""
                SELECT id, stage, kind, source, file_name AS fileName, size_bytes AS sizeBytes,
                       effective_at AS effectiveAt, file_missing AS fileMissing
                FROM stage_file WHERE enterprise_project_id = ? ORDER BY id
                """).param(epId).query().listOfRows();
    }
}
