package com.smeconsultant;

import com.smeconsultant.infra.doc.DocxReader;
import com.smeconsultant.infra.doc.ScoringEngine;
import com.smeconsultant.infra.doc.ScoringRules;
import com.smeconsultant.infra.doc.XlsxSurveyParser;
import com.smeconsultant.config.AppProperties;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 黄金样例文件回归：xlsx 解析 + 评分 = 期望值；docx 初筛表可读；模板渲染无残留占位符。
 */
class GoldenSampleTest {

    static ScoringRules rules;
    static XlsxSurveyParser parser;
    static ScoringEngine engine;
    static Path templates;

    @BeforeAll
    static void setup() {
        templates = Paths.get("..", "templates").toAbsolutePath().normalize();
        rules = new ScoringRules(new AppProperties(templates.toString(), "./target/uploads",
                new AppProperties.Ai("mock", "", "", "", "", "", "", 60),
                new AppProperties.Task(2, 1000)));
        parser = new XlsxSurveyParser();
        engine = new ScoringEngine(rules);
    }

    @Test
    void surveySampleA() throws Exception {
        byte[] xlsx = Files.readAllBytes(templates.resolve("samples/样例A-评测调研表-已填写.xlsx"));
        var out = parser.parse(xlsx, rules);
        assertTrue(out.errors().isEmpty(), () -> "解析错误: " + out.errors());
        var r = engine.score(out.chosen());
        assertEquals(32, r.total());
        assertEquals("一级", r.level());
        assertEquals("无系统", out.systemsLabels().get(0));
        assertEquals("楚天云溪机械制造有限公司", out.meta().get("name"));
    }

    @Test
    void surveySampleB() throws Exception {
        byte[] xlsx = Files.readAllBytes(templates.resolve("samples/样例B-评测调研表-已填写.xlsx"));
        var out = parser.parse(xlsx, rules);
        var r = engine.score(out.chosen());
        assertEquals(49, r.total());
        assertEquals("二级", r.level());
        assertEquals("已有财务系统", out.systemsLabels().get(0));
    }

    @Test
    void surveySampleC() throws Exception {
        byte[] xlsx = Files.readAllBytes(templates.resolve("samples/样例C-评测调研表-已填写.xlsx"));
        var out = parser.parse(xlsx, rules);
        var r = engine.score(out.chosen());
        assertEquals(65, r.total());
        assertEquals("三级", r.level());
        assertEquals("已有ERP系统", out.systemsLabels().get(0));
    }

    @Test
    void screeningSampleReadable() throws Exception {
        byte[] docx = Files.readAllBytes(templates.resolve("samples/样例A-初筛调研表-已填写.docx"));
        Map<String, String> pairs = new DocxReader().readLabelValuePairs(docx);
        assertTrue(pairs.containsKey("企业名称"));
        assertEquals("楚天云溪机械制造有限公司", pairs.get("企业名称"));
        String checked = DocxReader.checkedOption(pairs.get("行业类型"));
        assertEquals("装备制造", checked);
        String conclusion = DocxReader.checkedOption(pairs.get("初筛结论"));
        assertEquals("约深度访谈", conclusion);
        String digitalBase = new DocxReader().paragraphAfter(docx, "现有数字化基础");
        assertTrue(digitalBase.contains("财务软件"));
    }

    @Test
    void templatesRenderWithoutResidual() throws Exception {
        // 用诊断模板验证渲染与残留检查
        byte[] tpl = Files.readAllBytes(templates.resolve("diagnosis/诊断报告模板-v1.docx"));
        Map<String, String> vars = new HashMap<>();
        for (String k : new String[]{"enterpriseName", "creditCode", "industry", "surveyDate",
                "totalScore", "level", "ruleVersion", "d1Score", "d2Score", "d3Score", "d4Score",
                "generatedAt", "ai:strengths", "ai:gaps", "ai:nextSteps", "ai:overview"}) {
            vars.put(k, "X-" + k);
        }
        byte[] rendered = new com.smeconsultant.infra.doc.DocxTemplateEngine().render(tpl, vars);
        assertTrue(!com.smeconsultant.infra.doc.DocxTemplateEngine.hasResidualPlaceholder(rendered),
                "渲染后不应残留占位符");
        // 读取回显（占位符应被替换为注入值）
        Map<String, String> pairs = new DocxReader().readLabelValuePairs(rendered);
        assertEquals("X-enterpriseName", pairs.get("企业名称"));
        assertEquals("X-ai:strengths", firstPara(rendered, "X-ai:strengths"));
    }

    private String firstPara(byte[] docx, String contains) throws Exception {
        try (XWPFDocument d = new XWPFDocument(new java.io.ByteArrayInputStream(docx))) {
            for (XWPFParagraph p : d.getParagraphs()) {
                if (p.getText() != null && p.getText().contains(contains)) {
                    return p.getText();
                }
            }
        }
        return "";
    }

    private String unused() {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        return b.toString();
    }
}
