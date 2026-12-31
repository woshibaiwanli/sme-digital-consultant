package com.smeconsultant.repo;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static com.smeconsultant.repo.Rows.ConversationRow;
import static com.smeconsultant.repo.Rows.MessageRow;
import static com.smeconsultant.repo.Rows.SurveyRow;

@Repository
public class AiRepo {

    private final JdbcClient jdbc;
    private final NamedParameterJdbcTemplate np;

    public AiRepo(JdbcClient jdbc, NamedParameterJdbcTemplate np) {
        this.jdbc = jdbc;
        this.np = np;
    }

    // ---- survey results ----
    public long insertSurvey(long epId, int total, String level, String ruleVersion,
                             String detailJson, String errorsJson) {
        return KeyGen.insert(np, """
                INSERT INTO survey_result (enterprise_project_id, total_score, level, rule_version, detail_json, errors_json)
                VALUES (:epId, :total, :level, :ruleVersion, :detailJson, :errorsJson)
                """, new MapSqlParameterSource().addValue("epId", epId).addValue("total", total).addValue("level", level).addValue("ruleVersion", ruleVersion).addValue("detailJson", detailJson).addValue("errorsJson", errorsJson));
    }

    public Optional<SurveyRow> latestSurvey(long epId) {
        return jdbc.sql("""
                SELECT id, enterprise_project_id AS enterpriseProjectId, total_score AS totalScore,
                       level, rule_version AS ruleVersion, detail_json AS detailJson,
                       errors_json AS errorsJson, created_at AS createdAt
                FROM survey_result WHERE enterprise_project_id = ? ORDER BY id DESC LIMIT 1
                """).param(epId).query(SurveyRow.class).optional();
    }

    // ---- conversations ----
    public long insertConversation(Long epId, long userId, String title) {
        return KeyGen.insert(np, "INSERT INTO ai_conversation (enterprise_project_id, owner_id, title) VALUES (:epId, :userId, :title)",
                new MapSqlParameterSource().addValue("epId", epId).addValue("userId", userId).addValue("title", title));
    }

    public Optional<ConversationRow> findConversation(long id) {
        return jdbc.sql("""
                SELECT id, enterprise_project_id AS enterpriseProjectId, owner_id AS ownerId,
                       title, deleted, created_at AS createdAt
                FROM ai_conversation WHERE id = ? AND deleted = FALSE
                """).param(id).query(ConversationRow.class).optional();
    }

    public List<ConversationRow> listConversations(long userId) {
        return jdbc.sql("""
                SELECT id, enterprise_project_id AS enterpriseProjectId, owner_id AS ownerId,
                       title, deleted, created_at AS createdAt
                FROM ai_conversation WHERE owner_id = ? AND deleted = FALSE ORDER BY id DESC
                """).param(userId).query(ConversationRow.class).list();
    }

    public void softDeleteConversation(long id, long userId) {
        jdbc.sql("UPDATE ai_conversation SET deleted = TRUE WHERE id = ? AND owner_id = ? AND deleted = FALSE")
                .param(id).param(userId).update();
    }

    /** 首条用户消息时把默认标题改为问题摘要（便于会话列表辨识）。 */
    public void updateConversationTitle(long id, String title) {
        jdbc.sql("UPDATE ai_conversation SET title = ? WHERE id = ?").param(title).param(id).update();
    }

    // ---- messages ----
    public long insertMessage(long convId, String role, String content, Long taskId, String fileRefJson) {
        return KeyGen.insert(np, """
                INSERT INTO ai_message (conversation_id, role, content, task_id, file_ref)
                VALUES (:convId, :role, :content, :taskId, :fileRef)
                """, new MapSqlParameterSource().addValue("convId", convId).addValue("role", role).addValue("content", content).addValue("taskId", taskId).addValue("fileRef", fileRefJson));
    }

    public List<MessageRow> listMessages(long convId) {
        return jdbc.sql("""
                SELECT id, conversation_id AS conversationId, role, content, task_id AS taskId,
                       file_ref AS fileRef, created_at AS createdAt
                FROM ai_message WHERE conversation_id = ? ORDER BY id
                """).param(convId).query(MessageRow.class).list();
    }

    public Optional<MessageRow> findMessage(long id) {
        return jdbc.sql("""
                SELECT id, conversation_id AS conversationId, role, content, task_id AS taskId,
                       file_ref AS fileRef, created_at AS createdAt
                FROM ai_message WHERE id = ?
                """).param(id).query(MessageRow.class).optional();
    }

    /** 智能体/任务占位消息：更新任务绑定与内容（重试时重新绑定新任务）。 */
    public void updateMessageTaskAndContent(long messageId, Long taskId, String content) {
        jdbc.sql("UPDATE ai_message SET task_id = ?, content = ? WHERE id = ?")
                .param(taskId).param(content).param(messageId).update();
    }

    public void updateMessageContent(long messageId, String content) {
        jdbc.sql("UPDATE ai_message SET content = ? WHERE id = ?").param(content).param(messageId).update();
    }

    public void updateMessageTask(long messageId, long taskId) {
        jdbc.sql("UPDATE ai_message SET task_id = ? WHERE id = ?").param(taskId).param(messageId).update();
    }

    // ---- snapshots ----
    public void insertSnapshot(long epId, String stage, Long fileId, String promptVersion,
                               String templateVersion, String model, String ruleVersion,
                               String inputJson, Long userId) {
        jdbc.sql("""
                INSERT INTO generation_snapshot (enterprise_project_id, stage, stage_file_id, prompt_version,
                  template_version, model_name, rule_version, input_json, created_by)
                VALUES (?,?,?,?,?,?,?,?,?)
                """).param(epId).param(stage).param(fileId).param(promptVersion).param(templateVersion)
                .param(model).param(ruleVersion).param(inputJson).param(userId).update();
    }

    // ---- operation log ----
    public void log(Long userId, String action, String targetType, String targetId, String detail) {
        jdbc.sql("INSERT INTO operation_log (user_id, action, target_type, target_id, detail) VALUES (?,?,?,?,?)")
                .param(userId).param(action).param(targetType).param(targetId).param(detail).update();
    }
}
