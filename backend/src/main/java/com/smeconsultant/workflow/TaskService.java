package com.smeconsultant.workflow;

import com.smeconsultant.common.BizException;
import com.smeconsultant.common.ErrorCodes;
import com.smeconsultant.repo.TaskRepo;
import com.smeconsultant.repo.Rows.TaskRow;
import org.springframework.stereotype.Service;

/**
 * 任务创建/查询/重试（幂等与并发上限在创建侧收敛）。
 */
@Service
public class TaskService {

    private static final long QUEUE_LIMIT = 50;

    private final TaskRepo tasks;

    public TaskService(TaskRepo tasks) {
        this.tasks = tasks;
    }

    public long create(String type, Long epId, String stage, String inputHash, Long userId) {
        if (epId != null && inputHash != null) {
            var active = tasks.findActiveByIdempotent(epId, type, inputHash);
            if (active.isPresent()) {
                return active.get().id(); // 幂等复用（仅 pending/running 期间）
            }
        }
        if (tasks.countPendingRunning() >= QUEUE_LIMIT) {
            throw new BizException(ErrorCodes.AI_QUEUE_FULL, "任务队列繁忙，请稍后再试");
        }
        return tasks.insert(type, epId, stage, inputHash, userId);
    }

    public TaskRow get(long id) {
        return tasks.find(id)
                .orElseThrow(() -> new BizException(ErrorCodes.TASK_NOT_FOUND, "任务不存在或已被清理"));
    }

    /** 失败任务重试：新建任务行（旧任务留作审计）。 */
    public long retry(long id, Long userId) {
        TaskRow t = get(id);
        if ("pending".equals(t.status()) || "running".equals(t.status())) {
            throw new BizException(ErrorCodes.TASK_RUNNING, "任务仍在执行中，请勿重复提交");
        }
        if (!"failed".equals(t.status()) || !Boolean.TRUE.equals(t.retryable())) {
            throw new BizException(ErrorCodes.TASK_NOT_RETRYABLE, "该任务不支持重试");
        }
        // 复制原任务的业务引用（bizRef）与智能体归属，旧任务行保留作审计
        return tasks.insertRetry(t, tasks.agentRunIdOf(id), userId);
    }
}
