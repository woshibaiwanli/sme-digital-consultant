-- V3__agent_unified.sql：Agent 作为统一入口所需的关联字段与产物表
-- 1) ai_task 关联发起它的智能体运行（前端据此把后台任务挂到对应助手消息上，并做权限校验）
ALTER TABLE ai_task ADD COLUMN agent_run_id BIGINT;
CREATE INDEX idx_ai_task_agent_run ON ai_task (agent_run_id);

-- 2) 智能体产物（报告改写结果、语音转写附件等会话内生成文件，可鉴权下载）
CREATE TABLE agent_artifact (
  id              BIGINT AUTO_INCREMENT PRIMARY KEY,
  conversation_id BIGINT       NOT NULL,
  run_id          BIGINT,
  user_id         BIGINT,
  name            VARCHAR(200) NOT NULL,
  mime            VARCHAR(120),
  size_bytes      BIGINT       NOT NULL DEFAULT 0,
  storage_key     VARCHAR(300) NOT NULL,
  created_at      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_agent_artifact_conv ON agent_artifact (conversation_id, id);
CREATE INDEX idx_agent_artifact_run ON agent_artifact (run_id);
