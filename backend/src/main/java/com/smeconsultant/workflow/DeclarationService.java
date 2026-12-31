package com.smeconsultant.workflow;

import com.smeconsultant.llm.LlmClient;
import com.smeconsultant.common.BizException;
import com.smeconsultant.common.ErrorCodes;
import com.smeconsultant.repo.AiRepo;
import com.smeconsultant.repo.CoreRepo;
import com.smeconsultant.repo.FileRepo;
import com.smeconsultant.repo.Rows.EpRow;
import com.smeconsultant.repo.Rows.EnterpriseRow;
import com.smeconsultant.repo.Rows.StageFileRow;
import com.smeconsultant.repo.Rows.SurveyRow;
import com.smeconsultant.repo.Rows.TaskRow;
import com.smeconsultant.repo.TaskRepo;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 申报书：信用代码（回写主档）→ 字段填充 + AI 章节 → 生成稿；附件 ≤5 个仅计上传件。
 */
@Service
public class DeclarationService {

    private static final Pattern CREDIT = Pattern.compile("^[0-9A-Za-z]{1,30}$");

    private final FileRepo files;
    private final FileService fileService;
    private final TaskRepo tasks;
    private final TaskService taskService;
    private final CoreRepo core;
    private final AiRepo aiRepo;
    private final GenSupport gen;
    private final LlmClient llm;
    private final StatusService status;
    private final ObjectMapper om = new ObjectMapper();

    public DeclarationService(FileRepo files, FileService fileService, TaskRepo tasks,
                              TaskService taskService, CoreRepo core, AiRepo aiRepo,
                              GenSupport gen, LlmClient llm, StatusService status) {
        this.files = files;
        this.fileService = fileService;
        this.tasks = tasks;
        this.taskService = taskService;
        this.core = core;
        this.aiRepo = aiRepo;
        this.gen = gen;
        this.llm = llm;
        this.status = status;
    }

    /** 设置统一社会信用代码（回写企业主档，避免一企业多项目重复填写）。 */
    public void setCreditCode(long epId, String creditCode, Long userId) {
        EpRow ep = core.getEp(epId).orElseThrow();
        String code = creditCode == null ? "" : creditCode.trim();
        if (code.isEmpty() || !CREDIT.matcher(code).matches()) {
            throw new BizException(ErrorCodes.CREDIT_CODE_REQUIRED,
                    "统一社会信用代码为必填项（1–30 位字母或数字）");
        }
        var old = core.getEnterprise(ep.enterpriseId()).map(EnterpriseRow::creditCode).orElse(null);
        core.updateCreditCode(ep.enterpriseId(), code);
        aiRepo.log(userId, "SET_CREDIT_CODE", "enterprise", String.valueOf(ep.enterpriseId()),
                "{\"old\":\"%s\",\"new\":\"%s\"}".formatted(old, code));
    }

    /** 发起申报书生成任务。 */
    public long generate(long epId, Long userId) {
        EpRow ep = core.getEp(epId).orElseThrow();
        status.requireCanEnterDeclaration(epId);
        String code = core.getEnterprise(ep.enterpriseId()).map(EnterpriseRow::creditCode).orElse(null);
        if (code == null || code.isBlank()) {
            throw new BizException(ErrorCodes.CREDIT_CODE_REQUIRED, "请先填写统一社会信用代码");
        }
        SurveyRow survey = aiRepo.latestSurvey(epId).orElse(null);
        String hash = ScreeningService.sha256((epId + "|" + code + "|" + (survey == null ? "" : survey.id()))
                .getBytes(StandardCharsets.UTF_8));
        return taskService.create("DECLARATION_GENERATE", epId, "declaration", hash, userId);
    }

    /** Worker：渲染申报书 docx。 */
    public void runGenerate(TaskRow task) {
        long epId = task.enterpriseProjectId();
        EpRow ep = core.getEp(epId).orElseThrow();
        EnterpriseRow ent = core.getEnterprise(ep.enterpriseId()).orElseThrow();
        SurveyRow survey = aiRepo.latestSurvey(epId).orElse(null);
        tasks.setProgress(task.id(), 25, "组装变量");
        Map<String, String> vars = gen.baseVars(ent, survey, ep.diagnosisLevel());
        vars.put("surveyDate", ep.surveyDate() == null ? "" : ep.surveyDate().toString());
        vars.put("digitalStage", ep.digitalStage() == null ? "" : ep.digitalStage());
        vars.put("systems", ep.existingSystem() == null ? "无系统" : ep.existingSystem());
        if (survey != null && survey.detailJson() != null) {
            try {
                JsonNode dims = om.readTree(survey.detailJson()).path("dims");
                double minRatio = 2;
                String worst = "生产制造数字化";
                for (JsonNode d : dims) {
                    double full = d.path("fullScore").asDouble();
                    double r = full == 0 ? 0 : d.path("score").asDouble() / full;
                    if (r < minRatio) {
                        minRatio = r;
                        worst = d.path("name").asText(worst);
                    }
                }
                vars.put("worstDim", worst);
            } catch (Exception ignore) {
                vars.put("worstDim", "生产制造数字化");
            }
        } else {
            vars.put("worstDim", "生产制造数字化");
        }

        tasks.setProgress(task.id(), 50, llm.isMock() ? "生成 AI 章节（演示模型）" : "生成 AI 章节");
        StringBuilder prompt = new StringBuilder("TASK=declaration\n");
        vars.forEach((k, v) -> prompt.append(k).append(": ").append(v).append('\n'));
        String system = """
                你是申报书写作助手。只输出一个 JSON 对象，不要输出任何其他文字或 markdown 代码块，键固定为：
                ai:companyProfile, ai:digitalBefore, ai:digitalBuild, ai:benefits, ai:effectiveness, ai:scenarios,
                ai:evidence_3_1_1, ai:evidence_3_1_2, ai:evidence_3_1_3,
                ai:plan_3_2_1, ai:plan_3_2_2, ai:plan_3_2_3, ai:plan_3_2_4, ai:plan_3_2_5, ai:plan_3_2_6, ai:plan_3_2_7
                全部 16 个键都必须给出字符串值；每段 60–200 字。规则：只使用输入"键: 值"中给出的事实；行业写法用输入中的 industry 值，不得写死任何具体行业；禁止编造输入中没有的金额、日期、企业名或信用代码。""";
        String json = llm.completeJson("generate", system, prompt.toString());
        JsonNode node;
        try {
            node = om.readTree(json);
        } catch (Exception e) {
            throw new BizException(ErrorCodes.AI_OUTPUT_UNPARSABLE, "生成结果无法解析，请重试");
        }
        List<String> keys = new ArrayList<>(List.of("ai:companyProfile", "ai:digitalBefore", "ai:digitalBuild",
                "ai:benefits", "ai:effectiveness", "ai:scenarios",
                "ai:evidence_3_1_1", "ai:evidence_3_1_2", "ai:evidence_3_1_3"));
        for (int i = 1; i <= 7; i++) {
            keys.add("ai:plan_3_2_" + i);
        }
        for (String key : keys) {
            String v = node.path(key).asText("");
            if (!v.isBlank()) {
                vars.put(key, v);
            }
        }

        tasks.setProgress(task.id(), 75, "渲染文档");
        byte[] rendered = gen.render(gen.loadTemplate("declaration/申报书模板-v1.docx"), vars);
        gen.checkResidual(rendered, "申报书");
        StageFileRow f = fileService.saveGenerated(epId, "declaration", "draft",
                "申报书-" + ent.name() + "-v1.docx", rendered, task.createdBy());
        tasks.setProgress(task.id(), 90, "记录快照");
        Map<String, Object> input = new LinkedHashMap<>(vars);
        input.remove("contactPhone");
        gen.snapshot(epId, "declaration", f.id(), "declaration-v1",
                llm.isMock() ? "mock" : null, null, input, task.createdBy());
        tasks.success(task.id(), GenSupport.Jsons.write(Map.of("fileId", f.id(), "fileName", f.fileName())),
                String.valueOf(f.id()));
    }

    /** 上传申报书附件（≤5 个仅计上传件，单个 ≤50MB；全量预校验后落盘）。 */
    public List<Long> uploadAttachments(long epId, List<MultipartFile> filesIn, Long userId) {
        if (filesIn == null || filesIn.isEmpty()) {
            throw new BizException(ErrorCodes.FILE_EMPTY, "请选择要上传的文件");
        }
        long existing = countCurrentAttachments(epId);
        if (existing + filesIn.size() > 5) {
            throw new BizException(ErrorCodes.FILE_COUNT_EXCEEDED, "文件数量已达上限，不可再传",
                    Map.of("max", 5));
        }
        // 预校验全部，再逐个保存（全或无）
        for (MultipartFile f : filesIn) {
            String ext = FileService.extOf(f.getOriginalFilename() == null ? "" : f.getOriginalFilename());
            if (!FileService.DECLARATION_ATTACHMENT.contains(ext)) {
                throw new BizException(ErrorCodes.FILE_FORMAT_UNSUPPORTED, "文件格式不支持，请重新上传",
                        List.of("allowed", FileService.DECLARATION_ATTACHMENT));
            }
            if (f.getSize() > 50 * FileService.MB) {
                throw new BizException(ErrorCodes.FILE_SIZE_EXCEEDED, "文件大小超过限制，请检查后重新上传");
            }
        }
        List<Long> ids = new ArrayList<>();
        for (MultipartFile f : filesIn) {
            StageFileRow row = fileService.saveUpload(epId, "declaration", "attachment", true, f,
                    FileService.DECLARATION_ATTACHMENT, 50 * FileService.MB, userId);
            ids.add(row.id());
        }
        return ids;
    }

    public long countCurrentAttachments(long epId) {
        List<StageFileRow> all = files.listByStage(epId, "declaration", "attachment");
        return all.stream().filter(f -> Boolean.TRUE.equals(f.fileMissing()) == false).count();
    }
}
