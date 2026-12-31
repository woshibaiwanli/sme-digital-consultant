package com.smeconsultant.workflow;

import com.smeconsultant.common.BizException;
import com.smeconsultant.common.ErrorCodes;
import com.smeconsultant.infra.doc.DocxTemplateEngine;
import com.smeconsultant.repo.AiRepo;
import com.smeconsultant.repo.CoreRepo;
import com.smeconsultant.repo.FileRepo;
import com.smeconsultant.repo.Rows.EnterpriseRow;
import com.smeconsultant.repo.Rows.SurveyRow;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 生成类服务的公共支撑：模板加载、系统变量组装、快照落库、残留占位符检查。
 */
@Service
public class GenSupport {

    public static final String PROMPT_VERSION = "prompts-v2";

    private final com.smeconsultant.config.AppProperties props;
    private final AiRepo aiRepo;
    private final DocxTemplateEngine engine;

    public GenSupport(com.smeconsultant.config.AppProperties props, AiRepo aiRepo, DocxTemplateEngine engine) {
        this.props = props;
        this.aiRepo = aiRepo;
        this.engine = engine;
    }

    public byte[] loadTemplate(String relPath) {
        Path p = Path.of(props.templatesDir(), relPath);
        if (!Files.exists(p)) {
            throw new BizException(ErrorCodes.INTERNAL_ERROR, "模板缺失：" + relPath + "，请先在 templates/ 目录放置该模板");
        }
        try {
            return Files.readAllBytes(p);
        } catch (IOException e) {
            throw new BizException(ErrorCodes.FILE_PARSE_FAILED, "模板读取失败：" + relPath);
        }
    }

    public DocxTemplateEngine engine() {
        return engine;
    }

    public byte[] render(byte[] templateBytes, Map<String, String> vars) {
        try {
            return engine.render(templateBytes, vars);
        } catch (IOException e) {
            throw new BizException(ErrorCodes.FILE_PARSE_FAILED, "模板渲染失败");
        }
    }

    /** 系统变量（诊断报告/解决方案/申报书共用子集）。 */
    public Map<String, String> baseVars(EnterpriseRow ent, SurveyRow survey, String level) {
        Map<String, String> v = new LinkedHashMap<>();
        v.put("enterpriseName", ent == null ? "" : nullSafe(ent.name()));
        v.put("creditCode", ent == null ? "" : nullSafe(ent.creditCode()));
        v.put("industry", ent == null ? "" : nullSafe(ent.industry()));
        v.put("registeredAddress", ent == null ? "" : nullSafe(ent.address()));
        v.put("employeeCount", ent == null || ent.employeeCount() == null ? "" : String.valueOf(ent.employeeCount()));
        v.put("contactName", ent == null ? "" : nullSafe(ent.contactName()));
        v.put("contactPhone", ent == null ? "" : nullSafe(ent.contactPhone()));
        if (survey != null) {
            v.put("totalScore", String.valueOf(survey.totalScore()));
            v.put("ruleVersion", nullSafe(survey.ruleVersion()));
        } else {
            v.put("totalScore", "");
            v.put("ruleVersion", "");
        }
        v.put("level", nullSafe(level));
        return v;
    }

    public void checkResidual(byte[] rendered, String stage) {
        try {
            if (DocxTemplateEngine.hasResidualPlaceholder(rendered)) {
                throw new BizException(ErrorCodes.AI_GEN_FAILED,
                        "生成的" + stage + "存在未填充的占位符，请重试或联系管理员");
            }
        } catch (IOException e) {
            throw new BizException(ErrorCodes.FILE_PARSE_FAILED, "生成结果校验失败");
        }
    }

    public void snapshot(long epId, String stage, Long fileId, String templateVersion,
                         String model, String ruleVersion, Map<String, Object> input, Long userId) {
        aiRepo.insertSnapshot(epId, stage, fileId, PROMPT_VERSION, templateVersion,
                model, ruleVersion, Jsons.write(input), userId);
    }

    public String dateStr(java.time.LocalDateTime t) {
        return t == null ? "" : t.format(DateTimeFormatter.ofPattern("yyyy-MM-dd"));
    }

    public static String nullSafe(String s) {
        return s == null ? "" : s;
    }

    /** 简易 JSON 工具（避免到处注入 ObjectMapper）。 */
    public static final class Jsons {
        private static final tools.jackson.databind.ObjectMapper OM =
                new tools.jackson.databind.ObjectMapper();

        private Jsons() {}

        public static String write(Object o) {
            try {
                return OM.writeValueAsString(o);
            } catch (Exception e) {
                return "{}";
            }
        }

        public static Map<String, Object> read(String s) {
            try {
                return OM.readValue(s == null ? "{}" : s,
                        new tools.jackson.core.type.TypeReference<Map<String, Object>>() {});
            } catch (Exception e) {
                return new LinkedHashMap<>();
            }
        }
    }
}
