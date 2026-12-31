package com.smeconsultant.repo;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static com.smeconsultant.repo.Rows.TaskRow;

@Repository
public class TaskRepo {

    private final JdbcClient jdbc;
    private final NamedParameterJdbcTemplate np;

    public TaskRepo(JdbcClient jdbc, NamedParameterJdbcTemplate np) {
        this.jdbc = jdbc;
        this.np = np;
    }

    public Optional<TaskRow> find(long id) {
        return jdbc.sql("""
                SELECT id, task_type AS taskType, enterprise_project_id AS enterpriseProjectId,
                       biz_ref AS bizRef, status, progress, stage, error_code AS errorCode,
                       error_msg AS errorMsg, retryable, input_hash AS inputHash, attempts,
                       result_json AS resultJson, created_by AS createdBy, created_at AS createdAt,
                       started_at AS startedAt, finished_at AS finishedAt
                FROM ai_task WHERE id = ?
                """).param(id).query(TaskRow.class).optional();
    }

    /** 幂等：同 (ep, type, hash) 且处于 pending/running 时复用已有任务（DEC-8）。 */
    public Optional<TaskRow> findActiveByIdempotent(long epId, String type, String hash) {
        return jdbc.sql("""
                SELECT id, task_type AS taskType, enterprise_project_id AS enterpriseProjectId,
                       biz_ref AS bizRef, status, progress, stage, error_code AS errorCode,
                       error_msg AS errorMsg, retryable, input_hash AS inputHash, attempts,
                       result_json AS resultJson, created_by AS createdBy, created_at AS createdAt,
                       started_at AS startedAt, finished_at AS finishedAt
                FROM ai_task
                WHERE enterprise_project_id = ? AND task_type = ? AND input_hash = ?
                  AND status IN ('pending','running')
                ORDER BY id DESC LIMIT 1
                """).param(epId).param(type).param(hash).query(TaskRow.class).optional();
    }

    public long insert(String type, Long epId, String stage, String hash, Long userId) {
        return KeyGen.insert(np, """
                INSERT INTO ai_task (task_type, enterprise_project_id, stage, input_hash, created_by)
                VALUES (:type, :epId, :stage, :hash, :userId)
                """, new MapSqlParameterSource().addValue("type", type).addValue("epId", epId).addValue("stage", stage).addValue("hash", hash).addValue("userId", userId));
    }

    public boolean claim(long id) {
        int n = jdbc.sql("""
                UPDATE ai_task SET status='running', started_at=CURRENT_TIMESTAMP, attempts = attempts + 1, progress = 5
                WHERE id = ? AND status = 'pending'
                """).param(id).update();
        return n == 1;
    }

    public List<Long> nextPendingIds(int limit) {
        return jdbc.sql("SELECT id FROM ai_task WHERE status='pending' ORDER BY id LIMIT ?")
                .param(limit).query(Long.class).list();
    }

    public void setProgress(long id, int progress, String stageLabel) {
        jdbc.sql("UPDATE ai_task SET progress = ?, stage = ? WHERE id = ?")
                .param(progress).param(stageLabel).param(id).update();
    }

    public void success(long id, String resultJson, String resultRef) {
        jdbc.sql("""
                UPDATE ai_task SET status='succeeded', progress=100, result_json=?, biz_ref=?,
                       finished_at=CURRENT_TIMESTAMP, error_code=NULL, error_msg=NULL
                WHERE id = ?
                """).param(resultJson).param(resultRef).param(id).update();
    }

    public void fail(long id, String code, String msg, boolean retryable) {
        jdbc.sql("""
                UPDATE ai_task SET status='failed', error_code=?, error_msg=?, retryable=?, finished_at=CURRENT_TIMESTAMP
                WHERE id = ?
                """).param(code).param(msg).param(retryable).param(id).update();
    }

    /** 启动自愈：重启时 running → failed（DEC-8：不自动重跑，用户手动重试）。 */
    public int recoverInterrupted() {
        return jdbc.sql("""
                UPDATE ai_task SET status='failed', retryable=TRUE,
                       error_code='INTERRUPTED_BY_RESTART', error_msg='服务重启中断，请点击重试',
                       finished_at=CURRENT_TIMESTAMP
                WHERE status = 'running'
                """).update();
    }

    public boolean isRetryable(long id) {
        Optional<TaskRow> t = find(id);
        return t.isPresent() && "failed".equals(t.get().status()) && Boolean.TRUE.equals(t.get().retryable());
    }

    public void updateBizRef(long id, String bizRef) {
        jdbc.sql("UPDATE ai_task SET biz_ref = ? WHERE id = ?").param(bizRef).param(id).update();
    }

    /** 同类型最新任务（用于详情页取最新抽取结果等）。 */
    public Optional<TaskRow> latestByType(long epId, String type, String status) {
        return jdbc.sql("""
                SELECT id, task_type AS taskType, enterprise_project_id AS enterpriseProjectId,
                       biz_ref AS bizRef, status, progress, stage, error_code AS errorCode,
                       error_msg AS errorMsg, retryable, input_hash AS inputHash, attempts,
                       result_json AS resultJson, created_by AS createdBy, created_at AS createdAt,
                       started_at AS startedAt, finished_at AS finishedAt
                FROM ai_task
                WHERE enterprise_project_id = ? AND task_type = ? AND status = ?
                ORDER BY id DESC LIMIT 1
                """).param(epId).param(type).param(status).query(TaskRow.class).optional();
    }

    public long countPendingRunning() {
        Long n = jdbc.sql("SELECT COUNT(*) FROM ai_task WHERE status IN ('pending','running')").query(Long.class).single();
        return n == null ? 0 : n;
    }

    public long countRunning() {
        Long n = jdbc.sql("SELECT COUNT(*) FROM ai_task WHERE status = 'running'").query(Long.class).single();
        return n == null ? 0 : n;
    }

    // ---- 智能体关联（V3）：任务归属到发起它的 agent_run ----

    /** 任务绑定到智能体运行（仅当尚未绑定时写入，避免幂等复用把别人的任务抢走）。 */
    public void bindAgentRunIfAbsent(long taskId, long runId) {
        jdbc.sql("UPDATE ai_task SET agent_run_id = ? WHERE id = ? AND agent_run_id IS NULL")
                .param(runId).param(taskId).update();
    }

    public Long agentRunIdOf(long taskId) {
        return jdbc.sql("SELECT agent_run_id FROM ai_task WHERE id = ?")
                .param(taskId).query(Long.class).optional().orElse(null);
    }

    /** 某次智能体运行触发的全部后台任务（含重试产生的旧失败任务，按 id 升序）。 */
    public List<com.smeconsultant.repo.Rows.AgentTaskView> findByAgentRun(long runId) {
        return jdbc.sql("""
                SELECT id, task_type AS taskType, enterprise_project_id AS enterpriseProjectId,
                       status, progress, stage, error_code AS errorCode, error_msg AS errorMsg,
                       retryable, created_at AS createdAt, finished_at AS finishedAt,
                       result_json AS resultJson
                FROM ai_task WHERE agent_run_id = ? ORDER BY id
                """).param(runId).query(com.smeconsultant.repo.Rows.AgentTaskView.class).list();
    }

    /**
     * 重试：按旧任务原样新建一条（复制 biz_ref / agent_run_id，否则重试后处理器拿不到业务引用）。
     * 旧任务保留作审计。
     */
    public long insertRetry(TaskRow old, Long agentRunId, Long userId) {
        return KeyGen.insert(np, """
                INSERT INTO ai_task (task_type, enterprise_project_id, stage, input_hash, created_by,
                                     biz_ref, agent_run_id)
                VALUES (:type, :epId, :stage, :hash, :userId, :bizRef, :runId)
                """, new MapSqlParameterSource()
                .addValue("type", old.taskType()).addValue("epId", old.enterpriseProjectId())
                .addValue("stage", old.stage()).addValue("hash", old.inputHash())
                .addValue("userId", userId).addValue("bizRef", old.bizRef())
                .addValue("runId", agentRunId));
    }
}
