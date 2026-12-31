package com.smeconsultant.workflow;

import com.smeconsultant.repo.Rows.TaskRow;
import com.smeconsultant.repo.TaskRepo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;

/**
 * 进程内任务 Worker：有界并发（默认 2）、轮询 ai_task、失败可重试。
 * 不做自动重跑（DEC-8）；重启时 running → INTERRUPTED_BY_RESTART（见 recover）。
 */
@Component
public class TaskWorker {

    private static final Logger log = LoggerFactory.getLogger(TaskWorker.class);

    private final TaskRepo tasks;
    private final TaskHandlers handlers;
    private final int concurrency;
    private final ExecutorService pool;
    private final Semaphore slots;

    public TaskWorker(TaskRepo tasks, TaskHandlers handlers,
                      com.smeconsultant.config.AppProperties props) {
        this.tasks = tasks;
        this.handlers = handlers;
        this.concurrency = Math.max(1, props.task().concurrency());
        this.pool = Executors.newFixedThreadPool(concurrency, r -> {
            Thread t = new Thread(r, "ai-worker");
            t.setDaemon(true);
            return t;
        });
        this.slots = new Semaphore(concurrency);
    }

    /** 启动自愈：重启后 running 任务置为可重试失败（不自动重跑）。 */
    @EventListener(ApplicationReadyEvent.class)
    public void recover() {
        int n = tasks.recoverInterrupted();
        if (n > 0) {
            log.warn("启动自愈：{} 个 running 任务被标记为 INTERRUPTED_BY_RESTART（可人工重试）", n);
        }
    }

    @Scheduled(fixedDelayString = "${app.task.poll-interval-ms:2000}")
    public void poll() {
        if (slots.availablePermits() == 0) {
            return;
        }
        int want = Math.min(slots.availablePermits(), concurrency);
        List<Long> ids = tasks.nextPendingIds(want);
        for (Long id : ids) {
            if (!slots.tryAcquire()) {
                break;
            }
            pool.submit(() -> {
                try {
                    runOne(id);
                } finally {
                    slots.release();
                }
            });
        }
    }

    private void runOne(long id) {
        // 原子认领（单 JVM 内实际无竞争，仍按状态位更新保证幂等）
        if (!tasks.claim(id)) {
            return;
        }
        TaskRow t = tasks.find(id).orElse(null);
        if (t == null) {
            return;
        }
        log.info("task {} {} start (running={}<= {})", id, t.taskType(), runningCount(), concurrency);
        try {
            handlers.run(t);
        } catch (com.smeconsultant.common.BizException e) {
            boolean retryable = e.retryableOverride() != null
                    ? e.retryableOverride()
                    : com.smeconsultant.common.ErrorCodes.retryableByDefault(e.code());
            tasks.fail(id, e.code(), e.getMessage(), retryable);
            log.warn("task {} failed code={} msg={}", id, e.code(), e.getMessage());
        } catch (Exception e) {
            tasks.fail(id, com.smeconsultant.common.ErrorCodes.INTERNAL_ERROR,
                    "服务内部错误，请重试或联系管理员", false);
            log.error("task {} crashed", id, e);
        }
    }

    private long runningCount() {
        try {
            return tasks.countRunning();
        } catch (Exception e) {
            return -1;
        }
    }

    // 保持 Map import 被使用（避免未用告警）
    @SuppressWarnings("unused")
    private static final Map<String, String> UNUSED = Map.of();
}
