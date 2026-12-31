package com.smeconsultant.repo;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

import static com.smeconsultant.repo.Rows.AgentRunRow;
import static com.smeconsultant.repo.Rows.AgentStepRow;

/**
 * 智能体运行状态与步骤仓储（agent_run / agent_step / agent_memory）。
 * 所有状态迁移都持久化在数据库：页面离开后可回来查看，失败可重试，运行全程可审计。
 */
@Repository
public class AgentRepo {

    private final JdbcClient jdbc;
    private final NamedParameterJdbcTemplate np;

    public AgentRepo(JdbcClient jdbc, NamedParameterJdbcTemplate np) {
        this.jdbc = jdbc;
        this.np = np;
    }

    private static final String RUN_COLS = """
            id, conversation_id AS conversationId, reply_message_id AS replyMessageId,
            task_id AS taskId, user_id AS userId, question, status, answer,
            error_code AS errorCode, error_msg AS errorMsg, steps_count AS stepsCount,
            max_steps AS maxSteps, model_id AS modelId, started_at AS startedAt,
            finished_at AS finishedAt, created_at AS createdAt
            """;

    public long insertRun(Long conversationId, Long replyMessageId, Long userId, String question,
                          int maxSteps, String modelId) {
        var ps = new MapSqlParameterSource()
                .addValue("convId", conversationId).addValue("replyId", replyMessageId)
                .addValue("userId", userId).addValue("question", question)
                .addValue("maxSteps", maxSteps).addValue("modelId", modelId);
        return KeyGen.insert(np, """
                INSERT INTO agent_run (conversation_id, reply_message_id, user_id, question, max_steps, model_id)
                VALUES (:convId, :replyId, :userId, :question, :maxSteps, :modelId)
                """, ps);
    }

    public Optional<AgentRunRow> findRun(long id) {
        return jdbc.sql("SELECT " + RUN_COLS + " FROM agent_run WHERE id = ?")
                .param(id).query(AgentRunRow.class).optional();
    }

    public Optional<AgentRunRow> findRunByTask(long taskId) {
        return jdbc.sql("SELECT " + RUN_COLS + " FROM agent_run WHERE task_id = ? ORDER BY id DESC LIMIT 1")
                .param(taskId).query(AgentRunRow.class).optional();
    }

    public void updateTaskId(long runId, long taskId) {
        jdbc.sql("UPDATE agent_run SET task_id = ? WHERE id = ?").param(taskId).param(runId).update();
    }

    /** 每次（重新）执行前重置：清空旧步骤、状态回到 RUNNING。 */
    public void resetForRun(long runId) {
        jdbc.sql("DELETE FROM agent_step WHERE run_id = ?").param(runId).update();
        jdbc.sql("""
                UPDATE agent_run SET status='RUNNING', answer=NULL, error_code=NULL, error_msg=NULL,
                       steps_count=0, started_at=CURRENT_TIMESTAMP, finished_at=NULL
                WHERE id = ?
                """).param(runId).update();
    }

    public void finishRun(long runId, String status, String answer, String errorCode,
                          String errorMsg, int stepsCount) {
        jdbc.sql("""
                UPDATE agent_run SET status=?, answer=?, error_code=?, error_msg=?,
                       steps_count=?, finished_at=CURRENT_TIMESTAMP
                WHERE id = ?
                """).param(status).param(answer).param(errorCode).param(errorMsg)
                .param(stepsCount).param(runId).update();
    }

    public void failRun(long runId, String errorCode, String errorMsg, int stepsCount) {
        finishRun(runId, "FAILED", null, errorCode, errorMsg, stepsCount);
    }

    public void insertStep(long runId, int seq, String type, String thought, String toolName,
                           String toolArgs, String observation, Boolean success, Long latencyMs) {
        var ps = new MapSqlParameterSource()
                .addValue("runId", runId).addValue("seq", seq).addValue("type", type)
                .addValue("thought", thought).addValue("toolName", toolName)
                .addValue("toolArgs", toolArgs).addValue("observation", observation)
                .addValue("success", success).addValue("latencyMs", latencyMs);
        np.update("""
                INSERT INTO agent_step (run_id, seq, type, thought, tool_name, tool_args, observation, success, latency_ms)
                VALUES (:runId, :seq, :type, :thought, :toolName, :toolArgs, :observation, :success, :latencyMs)
                """, ps);
    }

    public List<AgentStepRow> listSteps(long runId) {
        return jdbc.sql("""
                SELECT id, run_id AS runId, seq, type, thought, tool_name AS toolName,
                       tool_args AS toolArgs, observation, success, latency_ms AS latencyMs,
                       created_at AS createdAt
                FROM agent_step WHERE run_id = ? ORDER BY seq, id
                """).param(runId).query(AgentStepRow.class).list();
    }

    public int countSteps(long runId) {
        Integer n = jdbc.sql("SELECT COUNT(*) FROM agent_step WHERE run_id = ?")
                .param(runId).query(Integer.class).single();
        return n == null ? 0 : n;
    }

    // ---- 会话记忆（agent_memory） ----

    public Optional<String> findMemory(long conversationId, String key) {
        return jdbc.sql("SELECT memory_value FROM agent_memory WHERE conversation_id = ? AND memory_key = ?")
                .param(conversationId).param(key).query(String.class).optional();
    }

    /** 先更新，未命中则插入（MySQL / H2 通用，不依赖 upsert 方言）。 */
    public void upsertMemory(long conversationId, String key, String value) {
        int updated = jdbc.sql("""
                UPDATE agent_memory SET memory_value = ?, updated_at = CURRENT_TIMESTAMP
                WHERE conversation_id = ? AND memory_key = ?
                """).param(value).param(conversationId).param(key).update();
        if (updated == 0) {
            jdbc.sql("""
                    INSERT INTO agent_memory (conversation_id, memory_key, memory_value)
                    VALUES (?,?,?)
                    """).param(conversationId).param(key).param(value).update();
        }
    }

    // ---- 产物（agent_artifact） ----

    private static final String ARTIFACT_COLS = """
            id, conversation_id AS conversationId, run_id AS runId, user_id AS userId,
            name, mime, size_bytes AS sizeBytes, storage_key AS storageKey, created_at AS createdAt
            """;

    public long insertArtifact(long conversationId, Long runId, Long userId, String name,
                               String mime, long sizeBytes, String storageKey) {
        return KeyGen.insert(np, """
                INSERT INTO agent_artifact (conversation_id, run_id, user_id, name, mime, size_bytes, storage_key)
                VALUES (:convId, :runId, :userId, :name, :mime, :size, :key)
                """, new MapSqlParameterSource()
                .addValue("convId", conversationId).addValue("runId", runId).addValue("userId", userId)
                .addValue("name", name).addValue("mime", mime).addValue("size", sizeBytes)
                .addValue("key", storageKey));
    }

    public Optional<Rows.AgentArtifactRow> findArtifact(long id) {
        return jdbc.sql("SELECT " + ARTIFACT_COLS + " FROM agent_artifact WHERE id = ?")
                .param(id).query(Rows.AgentArtifactRow.class).optional();
    }

    public List<Rows.AgentArtifactRow> listArtifactsByRun(long runId) {
        return jdbc.sql("SELECT " + ARTIFACT_COLS + " FROM agent_artifact WHERE run_id = ? ORDER BY id")
                .param(runId).query(Rows.AgentArtifactRow.class).list();
    }

    public List<Rows.AgentArtifactRow> listArtifactsByConversation(long conversationId) {
        return jdbc.sql("SELECT " + ARTIFACT_COLS + " FROM agent_artifact WHERE conversation_id = ? ORDER BY id")
                .param(conversationId).query(Rows.AgentArtifactRow.class).list();
    }
}
