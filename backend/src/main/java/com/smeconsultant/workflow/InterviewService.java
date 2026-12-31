package com.smeconsultant.workflow;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.smeconsultant.llm.LlmClient;
import com.smeconsultant.common.BizException;
import com.smeconsultant.common.ErrorCodes;
import com.smeconsultant.infra.doc.DocxReader;
import com.smeconsultant.infra.doc.ScoringEngine;
import com.smeconsultant.infra.doc.ScoringRules;
import com.smeconsultant.infra.doc.XlsxSurveyParser;
import com.smeconsultant.repo.AiRepo;
import com.smeconsultant.repo.CoreRepo;
import com.smeconsultant.repo.FileRepo;
import com.smeconsultant.repo.TaskRepo;
import com.smeconsultant.repo.Rows.EnterpriseRow;
import com.smeconsultant.repo.Rows.EpRow;
import com.smeconsultant.repo.Rows.StageFileRow;
import com.smeconsultant.repo.Rows.SurveyRow;
import com.smeconsultant.repo.Rows.TaskRow;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 深度访谈：评测表解析 → 确定性评分 → 诊断报告生成。
 */
@Service
public class InterviewService {

    private final FileRepo files;
    private final FileService fileService;
    private final TaskRepo tasks;
    private final TaskService taskService;
    private final CoreRepo core;
    private final AiRepo aiRepo;
    private final ScoringRules rules;
    private final ScoringEngine engine;
    private final XlsxSurveyParser parser;
    private final GenSupport gen;
    private final LlmClient llm;
    private final ObjectMapper om = new ObjectMapper();

    public InterviewService(FileRepo files, FileService fileService, TaskRepo tasks,
                            TaskService taskService, CoreRepo core, AiRepo aiRepo,
                            ScoringRules rules, ScoringEngine engine, XlsxSurveyParser parser,
                            GenSupport gen, LlmClient llm) {
        this.files = files;
        this.fileService = fileService;
        this.tasks = tasks;
        this.taskService = taskService;
        this.core = core;
        this.aiRepo = aiRepo;
        this.rules = rules;
        this.engine = engine;
        this.parser = parser;
        this.gen = gen;
        this.llm = llm;
    }

    /** 上评测调研表（解析+算分为异步任务）。 */
    public Map<String, Object> upload(long epId, MultipartFile file, Long userId) {
        StageFileRow f = fileService.saveUpload(epId, "interview", "input", false, file,
                FileService.XLSX, 20 * FileService.MB, userId);
        String hash = ScreeningService.sha256(fileService.readFile(f.id()));
        long taskId = taskService.create("SURVEY_PARSE", epId, "interview", hash, userId);
        tasks.updateBizRef(taskId, String.valueOf(f.id()));
        return Map.of("taskId", taskId, "fileId", f.id());
    }

    /**
     * 同步处理评测表（供智能体工具使用）。保存上传件 + 确定性解析评分（无 LLM，秒级完成），
     * 返回评分结果；解析或校验失败直接抛 BizException（不消耗后台任务）。
     */
    public Map<String, Object> scoreNow(long epId, MultipartFile file, Long userId) {
        StageFileRow f = fileService.saveUpload(epId, "interview", "input", false, file,
                FileService.XLSX, 20 * FileService.MB, userId);
        Map<String, Object> result = parseAndScore(epId, f.id(), null, userId);
        Map<String, Object> out = new LinkedHashMap<>(result);
        out.put("epId", epId);
        out.put("fileId", f.id());
        out.put("note", "评分完成（确定性规则计算）。如需生成诊断报告，请调用 report_generate");
        return out;
    }

    /** Worker：解析 + 评分（确定性代码，禁止模型算分）。 */
    public void runParse(TaskRow task) {
        long fileId = Long.parseLong(task.bizRef() == null ? "0" : task.bizRef());
        Map<String, Object> result = parseAndScore(task.enterpriseProjectId(), fileId, task.id(), task.createdBy());
        tasks.success(task.id(), GenSupport.Jsons.write(result), String.valueOf(result.get("surveyId")));
    }

    /** 解析 xlsx + 评分并把结果落库（taskId 可空：智能体同步调用时无需任务进度）。 */
    private Map<String, Object> parseAndScore(long epId, long fileId, Long taskId, Long userId) {
        byte[] bytes = fileService.readFile(fileId);
        if (taskId != null) tasks.setProgress(taskId, 40, "解析评测表");
        XlsxSurveyParser.ParseOutput out = parser.parse(bytes, rules);
        if (!out.errors().isEmpty()) {
            throw new BizException(ErrorCodes.AI_EXTRACT_INVALID,
                    "评测表识别存在错误，共 %d 条，请修正后重新上传".formatted(out.errors().size()),
                    Map.of("errors", out.errors()));
        }
        if (taskId != null) tasks.setProgress(taskId, 70, "计算得分");
        ScoringEngine.Result r = engine.score(out.chosen());
        // 现有系统写回（用于解决方案映射）
        if (!out.systemsLabels().isEmpty()) {
            core.updateScreeningFields(epId, null, null, null, null,
                    out.systemsLabels().get(0), null);
        }
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("dims", r.dims());
        detail.put("chosen", r.chosen());
        long surveyId = aiRepo.insertSurvey(epId, r.total(), r.level(),
                rules.version(), GenSupport.Jsons.write(detail), null);
        if (taskId != null) tasks.setProgress(taskId, 95, "保存得分");
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("surveyId", surveyId);
        result.put("totalScore", r.total());
        result.put("level", r.level());
        result.put("dims", r.dims());
        if (!out.systemsLabels().isEmpty()) {
            result.put("existingSystem", out.systemsLabels().get(0));
        }
        return result;
    }

    /** 发起诊断报告生成任务。 */
    public long generateReport(long epId, Long userId) {
        SurveyRow survey = aiRepo.latestSurvey(epId)
                .orElseThrow(() -> new BizException(ErrorCodes.DIAGNOSIS_MISSING,
                        "请先上传评测调研表并完成识别",
                        Map.of("reason", "NO_REPORT")));
        String hash = ScreeningService.sha256((epId + "|" + survey.id() + "|diagnosis-v1")
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return taskService.create("REPORT_GENERATE", epId, "interview", hash, userId);
    }

    /** Worker：渲染诊断报告 docx。 */
    public void runReport(TaskRow task) {
        long epId = task.enterpriseProjectId();
        EpRow ep = core.getEp(epId).orElseThrow();
        EnterpriseRow ent = core.getEnterprise(ep.enterpriseId()).orElseThrow();
        SurveyRow survey = aiRepo.latestSurvey(epId)
                .orElseThrow(() -> new BizException(ErrorCodes.DIAGNOSIS_MISSING,
                        "缺少评测结果，无法生成诊断报告", Map.of("reason", "NO_REPORT")));
        tasks.setProgress(task.id(), 30, "组装变量");
        Map<String, String> vars = gen.baseVars(ent, survey, survey.level());
        List<ScoringEngine.DimScore> dims = readDims(survey.detailJson());
        ScoringEngine.DimScore best = dims.stream().max((a, b) ->
                Double.compare(ratio(a), ratio(b))).orElse(null);
        ScoringEngine.DimScore worst = dims.stream().min((a, b) ->
                Double.compare(ratio(a), ratio(b))).orElse(null);
        vars.put("surveyDate", ep.surveyDate() == null ? "" : ep.surveyDate().toString());
        vars.put("d1Score", dim(dims, "D1"));
        vars.put("d2Score", dim(dims, "D2"));
        vars.put("d3Score", dim(dims, "D3"));
        vars.put("d4Score", dim(dims, "D4"));
        vars.put("generatedAt", java.time.LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")));
        if (best != null) {
            vars.put("bestDim", best.name());
            vars.put("bestDimScore", String.valueOf(best.score()));
            vars.put("bestDimFull", String.valueOf(best.fullScore()));
        }
        if (worst != null) {
            vars.put("worstDim", worst.name());
            vars.put("worstDimScore", String.valueOf(worst.score()));
            vars.put("worstDimFull", String.valueOf(worst.fullScore()));
        }
        vars.put("digitalStage", nullSafe(ep.digitalStage()));
        vars.put("systems", nullSafe(ep.existingSystem()));

        tasks.setProgress(task.id(), 55, llm.isMock() ? "生成 AI 段落（演示模型）" : "生成 AI 段落");
        StringBuilder prompt = new StringBuilder("TASK=report\n");
        vars.forEach((k, v) -> prompt.append(k).append(": ").append(v).append('\n'));
        String system = """
                你是诊断报告写作助手。只输出一个 JSON 对象，不要输出任何其他文字或 markdown 代码块，格式：
                {"ai:strengths":"优势亮点段落(80-150字)","ai:gaps":"主要短板段落(80-150字)","ai:nextSteps":"改进方向建议段落(80-150字)","ai:overview":"总体评估段落(80-150字)"}
                规则：四个键都必须给出；只使用输入"键: 值"中给出的事实（企业名称、行业、总分、等级、各维度得分、数字化阶段、现有系统），禁止编造输入中没有的数字、日期或名称。""";
        String json = llm.completeJson("generate", system, prompt.toString());
        JsonNode node = parseOrThrow(json);
        for (String key : List.of("ai:strengths", "ai:gaps", "ai:nextSteps", "ai:overview")) {
            String v = node.path(key).asText("");
            if (!v.isBlank()) {
                vars.put(key, v);
            }
        }

        tasks.setProgress(task.id(), 75, "渲染文档");
        byte[] rendered = gen.render(gen.loadTemplate("diagnosis/诊断报告模板-v1.docx"), vars);
        gen.checkResidual(rendered, "诊断报告");
        StageFileRow f = fileService.saveGenerated(epId, "interview", "report",
                "诊断报告-" + ent.name() + "-v1.docx", rendered, task.createdBy());
        core.setDiagnosisLevel(epId, survey.level());
        tasks.setProgress(task.id(), 90, "记录快照");
        Map<String, Object> input = new LinkedHashMap<>(vars);
        input.remove("contactPhone");
        gen.snapshot(epId, "interview", f.id(), "diagnosis-v1", llm.isMock() ? "mock" : null,
                rules.version(), input, task.createdBy());
        tasks.success(task.id(), GenSupport.Jsons.write(Map.of(
                        "fileId", f.id(), "level", survey.level(), "fileName", f.fileName())),
                String.valueOf(f.id()));
    }

    private double ratio(ScoringEngine.DimScore d) {
        return d.fullScore() == 0 ? 0 : (double) d.score() / d.fullScore();
    }

    private String dim(List<ScoringEngine.DimScore> dims, String code) {
        return dims.stream().filter(d -> d.code().equals(code)).findFirst()
                .map(d -> String.valueOf(d.score())).orElse("0");
    }

    private List<ScoringEngine.DimScore> readDims(String detailJson) {
        try {
            JsonNode n = om.readTree(detailJson == null ? "{}" : detailJson);
            return om.convertValue(n.path("dims"),
                    om.getTypeFactory().constructCollectionType(List.class, ScoringEngine.DimScore.class));
        } catch (Exception e) {
            return List.of();
        }
    }

    private JsonNode parseOrThrow(String json) {
        try {
            return om.readTree(json);
        } catch (Exception e) {
            throw new BizException(ErrorCodes.AI_OUTPUT_UNPARSABLE, "生成结果无法解析，请重试");
        }
    }

    private static String nullSafe(String s) {
        return s == null ? "" : s;
    }

    /** 详情页最新得分。 */
    public SurveyRow latestSurvey(long epId) {
        return aiRepo.latestSurvey(epId).orElse(null);
    }

    public String checkedOption(String raw) {
        return DocxReader.checkedOption(raw);
    }
}
