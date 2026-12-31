package com.smeconsultant.workflow;

import com.smeconsultant.common.BizException;
import com.smeconsultant.common.ErrorCodes;
import com.smeconsultant.infra.doc.ScoringEngine;
import com.smeconsultant.repo.AiRepo;
import com.smeconsultant.repo.CoreRepo;
import com.smeconsultant.repo.FileRepo;
import com.smeconsultant.repo.Rows.EpRow;
import com.smeconsultant.repo.Rows.EnterpriseRow;
import com.smeconsultant.repo.Rows.StageFileRow;
import com.smeconsultant.repo.Rows.SurveyRow;
import com.smeconsultant.repo.Rows.TaskRow;
import com.smeconsultant.repo.TaskRepo;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 解决方案：准入 gate（< 二级）→ 勾选映射 → 模板渲染；或人工上传。
 */
@Service
public class SolutionService {

    private final FileRepo files;
    private final FileService fileService;
    private final TaskRepo tasks;
    private final TaskService taskService;
    private final CoreRepo core;
    private final AiRepo aiRepo;
    private final ScoringEngine engine;
    private final GenSupport gen;
    private final StatusService status;

    public SolutionService(FileRepo files, FileService fileService, TaskRepo tasks,
                           TaskService taskService, CoreRepo core, AiRepo aiRepo,
                           ScoringEngine engine, GenSupport gen, StatusService status) {
        this.files = files;
        this.fileService = fileService;
        this.tasks = tasks;
        this.taskService = taskService;
        this.core = core;
        this.aiRepo = aiRepo;
        this.engine = engine;
        this.gen = gen;
        this.status = status;
    }

    /** 智能生成（前端按钮 + 后端接口共用同一 gate；绕过前端直调接口必须被拦）。 */
    public long generate(long epId, Long userId) {
        status.requireGenerationAllowed(epId);
        EpRow ep = core.getEp(epId).orElseThrow();
        String label = ep.existingSystem();
        String key = engine.solutionKey(label == null ? List.of() : List.of(label));
        if (key == null) {
            throw new BizException(ErrorCodes.SCORING_FAILED,
                    "无法根据评测表的系统勾选映射解决方案，请人工上传方案",
                    Map.of("reason", "SOLUTION_MAPPING_UNRESOLVED"));
        }
        SurveyRow survey = aiRepo.latestSurvey(epId).orElse(null);
        String hash = ScreeningService.sha256((epId + "|" + ep.diagnosisLevel() + "|" + key
                + "|" + (survey == null ? "" : survey.id())).getBytes(StandardCharsets.UTF_8));
        long taskId = taskService.create("SOLUTION_GENERATE", epId, "solution", hash, userId);
        tasks.updateBizRef(taskId, key);
        return taskId;
    }

    /** 上传解决方案（doc/docx/pdf，≤20MB）。 */
    public Map<String, Object> upload(long epId, MultipartFile file, Long userId) {
        StageFileRow f = fileService.saveUpload(epId, "solution", "plan", true, file,
                Set.of("doc", "docx", "pdf"), 20 * FileService.MB, userId);
        return Map.of("fileId", f.id());
    }

    /** Worker：渲染方案 docx。 */
    public void runGenerate(TaskRow task) {
        long epId = task.enterpriseProjectId();
        EpRow ep = core.getEp(epId).orElseThrow();
        EnterpriseRow ent = core.getEnterprise(ep.enterpriseId()).orElseThrow();
        String key = task.bizRef() == null ? "NONE" : task.bizRef();
        String templateRel = switch (key) {
            case "ERP" -> "solution/解决方案-已有ERP系统-v1.docx";
            case "FINANCE" -> "solution/解决方案-已有财务系统-v1.docx";
            default -> "solution/解决方案-无系统-v1.docx";
        };
        String variant = switch (key) {
            case "ERP" -> "已有ERP系统";
            case "FINANCE" -> "已有财务系统";
            default -> "无系统";
        };
        tasks.setProgress(task.id(), 50, "渲染方案文档");
        Map<String, String> vars = new LinkedHashMap<>();
        vars.put("enterpriseName", ent.name());
        vars.put("level", ep.diagnosisLevel() == null ? "" : ep.diagnosisLevel());
        StageFileRow report = files.current(epId, "interview", "report").orElse(null);
        vars.put("diagnosisDate", report == null ? "" : gen.dateStr(report.effectiveAt()));
        aiRepo.latestSurvey(epId).ifPresent(s -> vars.put("totalScore", String.valueOf(s.totalScore())));
        if (!vars.containsKey("totalScore")) {
            vars.put("totalScore", "");
        }
        byte[] rendered = gen.render(gen.loadTemplate(templateRel), vars);
        gen.checkResidual(rendered, "解决方案");
        StageFileRow f = fileService.saveGenerated(epId, "solution", "plan",
                "解决方案-" + variant + "-" + ent.name() + "-v1.docx", rendered, task.createdBy());
        gen.snapshot(epId, "solution", f.id(), templateRel, "deterministic", null,
                Map.of("variant", variant, "key", key), task.createdBy());
        tasks.success(task.id(), GenSupport.Jsons.write(Map.of(
                        "fileId", f.id(), "variant", variant, "fileName", f.fileName())),
                String.valueOf(f.id()));
    }
}
