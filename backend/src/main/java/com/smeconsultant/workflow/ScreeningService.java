package com.smeconsultant.workflow;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.smeconsultant.llm.LlmClient;
import com.smeconsultant.common.BizException;
import com.smeconsultant.common.ErrorCodes;
import com.smeconsultant.infra.doc.DocxReader;
import com.smeconsultant.repo.AiRepo;
import com.smeconsultant.repo.CoreRepo;
import com.smeconsultant.repo.FileRepo;
import com.smeconsultant.repo.TaskRepo;
import com.smeconsultant.repo.Rows.EpRow;
import com.smeconsultant.repo.Rows.StageFileRow;
import com.smeconsultant.repo.Rows.TaskRow;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 初筛：上传 → AI 抽取（含校验错误清单）→ 人工修正 → 结论分支。
 */
@Service
public class ScreeningService {

    public static final Set<String> YEAR_OUTPUT = Set.of("2000万以下（小微）", "2000万-5000万", "5000万-1亿", "1-5亿", "5亿以上");
    public static final Set<String> INDUSTRY = Set.of("装备制造", "电子信息", "纺织服装", "新型建材", "生物医药",
            "食品加工", "化工新材料", "汽车零部件", "其他");
    public static final Set<String> DIGITAL_STAGE = Set.of("无系统", "单点系统（孤岛）", "系统集成（打通）", "智能化（数据分析）");
    public static final Set<String> WILLINGNESS = Set.of("高（主动想做）", "中（被政策推动）", "低（仅完成指标）");
    public static final Set<String> PRIORITY = Set.of("A 优先跟进", "B 适时跟进", "C 暂缓");
    public static final Set<String> CONCLUSION = Set.of("约深度访谈", "暂不跟进");

    private final FileRepo files;
    private final FileService fileService;
    private final TaskRepo tasks;
    private final TaskService taskService;
    private final CoreRepo core;
    private final AiRepo aiRepo;
    private final LlmClient llm;
    private final ObjectMapper om = new ObjectMapper();

    public ScreeningService(FileRepo files, FileService fileService, TaskRepo tasks,
                            TaskService taskService, CoreRepo core, AiRepo aiRepo, LlmClient llm) {
        this.files = files;
        this.fileService = fileService;
        this.tasks = tasks;
        this.taskService = taskService;
        this.core = core;
        this.aiRepo = aiRepo;
        this.llm = llm;
    }

    /** 上传初筛调研表（替换视为新版本）。 */
    public Map<String, Object> upload(long epId, org.springframework.web.multipart.MultipartFile file, Long userId) {
        StageFileRow f = fileService.saveUpload(epId, "screening", "form", true, file,
                FileService.DOC_DOCX, 20 * FileService.MB, userId);
        String hash = sha256(fileService.readFile(f.id()));
        long taskId = taskService.create("SCREEN_EXTRACT", epId, "screening", hash, userId);
        tasks.setProgress(taskId, 10, "已接收文件");
        // bizRef 记录文件 id 供 handler 使用
        jdbcUpdateBizRef(taskId, String.valueOf(f.id()));
        return Map.of("taskId", taskId, "fileId", f.id());
    }

    private void jdbcUpdateBizRef(long taskId, String bizRef) {
        tasks.updateBizRef(taskId, bizRef);
    }

    /** Worker 入口：解析 + 抽取 + 校验。 */
    public void runExtract(TaskRow task) {
        long fileId = Long.parseLong(task.bizRef() == null ? "0" : task.bizRef());
        StageFileRow f = files.getFile(fileId).orElseThrow();
        tasks.setProgress(task.id(), 30, "解析文档");
        byte[] bytes = fileService.readFile(fileId);
        DocxReader reader = new DocxReader();
        Map<String, String> pairs;
        String digitalBase;
        try {
            pairs = reader.readLabelValuePairs(bytes);
            digitalBase = reader.paragraphAfter(bytes, "现有数字化基础");
        } catch (java.io.IOException e) {
            throw new BizException(ErrorCodes.FILE_PARSE_FAILED, "初筛调研表解析失败，请确认文件为有效 docx");
        }
        StringBuilder prompt = new StringBuilder("TASK=screening_extract\n");
        pairs.forEach((k, v) -> {
            String val = switch (k) {
                case "年产值区间", "行业类型", "数字化阶段", "改造意愿度", "现有数字化系统", "优先级", "初筛结论" -> {
                    String c = DocxReader.checkedOption(v);
                    yield c == null ? "" : c;
                }
                default -> v;
            };
            prompt.append(k).append(": ").append(val).append('\n');
        });
        prompt.append("数字化基础简述: ").append(digitalBase).append('\n');
        tasks.setProgress(task.id(), 60, llm.isMock() ? "AI 抽取（演示模型）" : "AI 抽取");
        String system = """
                你是初筛调研表字段抽取助手。输入是"标签: 值"行。只输出一个 JSON 对象，不要输出任何其他文字或 markdown 代码块，格式：
                {"fields":{"name":"企业名称","address":"注册地址","employees":"员工人数","yearOutput":"年产值区间","industry":"行业类型","surveyDate":"调研日期(yyyy-MM-dd)","contact":"客户联系人","digitalStage":"数字化阶段","willingness":"改造意愿度","systems":"现有数字化系统","priority":"优先级","conclusion":"初筛结论(约深度访谈|暂不跟进)","remark":"备注","digitalBase":"数字化基础简述"}}
                规则：只收录输入中存在且非空的标签；缺失的键不要出现在输出里；值原样保留，不要推断编造。""";
        String json = llm.completeJson("extract", system, prompt.toString());
        JsonNode node;
        try {
            node = om.readTree(json);
        } catch (Exception e) {
            throw new BizException(ErrorCodes.AI_OUTPUT_UNPARSABLE, "识别结果无法解析，请重试");
        }
        tasks.setProgress(task.id(), 85, "字段校验");
        Map<String, Object> fields = new LinkedHashMap<>();
        JsonNode fn = node.path("fields");
        for (String k : List.of("name", "address", "employees", "yearOutput", "industry", "surveyDate",
                "contact", "digitalStage", "willingness", "systems", "priority", "conclusion",
                "remark", "digitalBase")) {
            JsonNode v = fn.path(k);
            if (!v.isMissingNode() && !v.isNull() && !v.asText().isBlank()) {
                fields.put(k, v.asText());
            }
        }
        List<Map<String, String>> errors = validate(fields);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("fields", fields);
        result.put("errors", errors);
        result.put("confidence", errors.isEmpty() ? 0.95 : 0.6);
        tasks.success(task.id(), writeJson(result), String.valueOf(fileId));
    }

    private List<Map<String, String>> validate(Map<String, Object> fields) {
        List<Map<String, String>> errors = new ArrayList<>();
        String name = (String) fields.get("name");
        if (name == null || name.isBlank()) {
            errors.add(Map.of("field", "name", "label", "企业名称", "reason", "缺失必填项"));
        }
        checkChoice(fields, "yearOutput", "年产值区间", YEAR_OUTPUT, errors);
        checkChoice(fields, "industry", "行业类型", INDUSTRY, errors);
        checkChoice(fields, "digitalStage", "数字化阶段", DIGITAL_STAGE, errors);
        checkChoice(fields, "willingness", "改造意愿度", WILLINGNESS, errors);
        checkChoice(fields, "systems", "现有数字化系统", null, errors);
        checkChoice(fields, "priority", "优先级", PRIORITY, errors);
        checkChoice(fields, "conclusion", "初筛结论", CONCLUSION, errors);
        String sd = (String) fields.get("surveyDate");
        if (sd != null) {
            try {
                LocalDate.parse(sd.trim().replace('/', '-'), DateTimeFormatter.ofPattern("yyyy-M-d"));
            } catch (Exception e) {
                try {
                    LocalDate.parse(sd.trim());
                } catch (Exception e2) {
                    errors.add(Map.of("field", "surveyDate", "label", "调研日期", "reason", "日期格式无法解析"));
                }
            }
        }
        return errors;
    }

    private void checkChoice(Map<String, Object> fields, String key, String label,
                             Set<String> allowed, List<Map<String, String>> errors) {
        Object v = fields.get(key);
        if (v == null || String.valueOf(v).isBlank()) {
            errors.add(Map.of("field", key, "label", label, "reason", "缺失勾选项"));
            return;
        }
        String s = String.valueOf(v);
        if (allowed != null && !allowed.contains(s) && !s.startsWith("其他")) {
            errors.add(Map.of("field", key, "label", label, "reason", "勾选项“" + s + "”不在选项列表中"));
        }
    }

    /** 人工修正保存（覆盖 AI 值并留痕；结论归一为代码枚举 INTERVIEW/PASS_ON）。 */
    public void applyFields(long epId, Map<String, Object> body, Long userId) {
        EpRow ep = core.getEp(epId).orElseThrow();
        String conclusionRaw = str(body.get("conclusion"));
        if (conclusionRaw == null) {
            throw new BizException(ErrorCodes.INTERNAL_ERROR, "初筛结论必须为：约深度访谈 / 暂不跟进");
        }
        String conclusion = switch (conclusionRaw) {
            case "约深度访谈", "INTERVIEW" -> "INTERVIEW";
            case "暂不跟进", "PASS_ON" -> "PASS_ON";
            default -> throw new BizException(ErrorCodes.INTERNAL_ERROR,
                    "初筛结论必须为：约深度访谈 / 暂不跟进");
        };
        Integer employees = null;
        Object empRaw = body.get("employees");
        if (empRaw != null) {
            String s = String.valueOf(empRaw).replaceAll("[^0-9]", "");
            if (!s.isBlank()) {
                employees = Integer.parseInt(s);
            }
        }
        String contact = str(body.get("contact"));
        String contactName = null;
        String contactPhone = null;
        if (contact != null && contact.contains(" ")) {
            String[] parts = contact.trim().split("\\s+");
            contactName = parts[0];
            if (parts.length > 1) {
                contactPhone = parts[1];
            }
        } else if (contact != null) {
            contactName = contact.trim();
        }
        core.updateEnterprise(ep.enterpriseId(), str(body.get("name")), null,
                str(body.get("industry")), employees, str(body.get("yearOutput")),
                str(body.get("address")), contactName, contactPhone);
        LocalDate surveyDate = null;
        String sd = str(body.get("surveyDate"));
        if (sd != null && !sd.isBlank()) {
            try {
                surveyDate = LocalDate.parse(sd.trim());
            } catch (Exception ignore) {
                // 保留原值
            }
        }
        core.updateScreeningFields(epId, surveyDate, str(body.get("digitalStage")),
                str(body.get("willingness")), str(body.get("priority")),
                str(body.get("systems")), conclusion);
        aiRepo.log(userId, "APPLY_SCREENING", "enterprise_project", String.valueOf(epId),
                "{\"conclusion\":\"%s\"}".formatted(conclusion));
    }

    /** 详情页所需的最新抽取结果。 */
    public Map<String, Object> latestExtract(long epId) {
        var jdbcTasks = tasks.latestByType(epId, "SCREEN_EXTRACT", "succeeded");
        if (jdbcTasks.isEmpty()) {
            return Map.of();
        }
        try {
            JsonNode n = om.readTree(jdbcTasks.get().resultJson());
            return om.convertValue(n, Map.class);
        } catch (Exception e) {
            return Map.of();
        }
    }

    private static String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    private String writeJson(Object o) {
        try {
            return om.writeValueAsString(o);
        } catch (Exception e) {
            return "{}";
        }
    }

    public static String sha256(byte[] data) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(data));
        } catch (Exception e) {
            return String.valueOf(data.length);
        }
    }
}
