package com.smeconsultant;

import com.smeconsultant.infra.doc.ScoringEngine;
import com.smeconsultant.infra.doc.ScoringRules;
import com.smeconsultant.config.AppProperties;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 确定性评分引擎回归（黄金样例：A=32 一级 / B=49 二级 / C=65 三级）。
 */
class ScoringEngineTest {

    static ScoringRules rules;
    static ScoringEngine engine;

    @BeforeAll
    static void setup() {
        String dir = Paths.get("..", "templates").toString();
        rules = new ScoringRules(new AppProperties(dir, "./target/uploads",
                new AppProperties.Ai("mock", "", "", "", "", "", "", 60),
                new AppProperties.Task(2, 1000)));
        engine = new ScoringEngine(rules);
    }

    private static Map<String, String> chosen(Object[][] pairs) {
        Map<String, String> m = new LinkedHashMap<>();
        for (Object[] p : pairs) {
            m.put((String) p[0], (String) p[1]);
        }
        return m;
    }

    @Test
    void levelBands() {
        assertEquals("一级", rules.levelOf(0));
        assertEquals("一级", rules.levelOf(44));
        assertEquals("二级", rules.levelOf(45));
        assertEquals("二级", rules.levelOf(59));
        assertEquals("三级", rules.levelOf(60));
        assertEquals("三级", rules.levelOf(79));
        assertEquals("四级", rules.levelOf(80));
        assertEquals("四级", rules.levelOf(100));
    }

    @Test
    void goldenA_oneLevel() {
        var r = engine.score(chosen(new Object[][]{
                {"D1-1", "部分覆盖"}, {"D1-2", "30%-60%"}, {"D1-3", "部分具备"}, {"D1-4", "兼职"},
                {"D2-1", "单点使用"}, {"D2-2", "部分使用"}, {"D2-3", "部分覆盖"}, {"D2-4", "简单台账"}, {"D2-5", "初步尝试"},
                {"D3-1", "20%-50%"}, {"D3-2", "单点使用"}, {"D3-3", "单点系统"}, {"D3-4", "纸质记录"}, {"D3-5", "无"},
                {"D4-1", "孤岛"}, {"D4-2", "无"}, {"D4-3", "无"}, {"D4-4", "支撑决策"}}));
        assertEquals(32, r.total());
        assertEquals("一级", r.level());
        assertEquals(100, r.dims().stream().mapToInt(ScoringEngine.DimScore::fullScore).sum());
    }

    @Test
    void goldenB_secondLevel() {
        var r = engine.score(chosen(new Object[][]{
                {"D1-1", "全覆盖"}, {"D1-2", "30%-60%"}, {"D1-3", "部分具备"}, {"D1-4", "兼职"},
                {"D2-1", "单点使用"}, {"D2-2", "全面使用"}, {"D2-3", "部分覆盖"}, {"D2-4", "简单台账"}, {"D2-5", "成熟运营"},
                {"D3-1", "20%-50%"}, {"D3-2", "单点使用"}, {"D3-3", "与生产打通"}, {"D3-4", "单点记录"}, {"D3-5", "无"},
                {"D4-1", "部分集成"}, {"D4-2", "手工备份"}, {"D4-3", "无"}, {"D4-4", "简单统计"}}));
        assertEquals(49, r.total());
        assertEquals("二级", r.level());
    }

    @Test
    void goldenC_thirdLevel() {
        var r = engine.score(chosen(new Object[][]{
                {"D1-1", "全覆盖"}, {"D1-2", "30%-60%"}, {"D1-3", "完备"}, {"D1-4", "兼职"},
                {"D2-1", "与业务打通"}, {"D2-2", "全面使用"}, {"D2-3", "全流程"}, {"D2-4", "简单台账"}, {"D2-5", "成熟运营"},
                {"D3-1", "高于50%"}, {"D3-2", "与设备联动"}, {"D3-3", "单点系统"}, {"D3-4", "全过程追溯"}, {"D3-5", "手工报表"},
                {"D4-1", "孤岛"}, {"D4-2", "无"}, {"D4-3", "基础防护"}, {"D4-4", "无"}}));
        assertEquals(65, r.total());
        assertEquals("三级", r.level());
    }

    @Test
    void solutionMapping_precedence() {
        assertEquals("ERP", engine.solutionKey(List.of("已有ERP系统")));
        assertEquals("FINANCE", engine.solutionKey(List.of("已有财务系统")));
        assertEquals("NONE", engine.solutionKey(List.of("无系统")));
        assertEquals("ERP", engine.solutionKey(List.of("已有财务系统", "已有ERP系统")));
    }

    @Test
    void fullScore_topLevel() {
        // 全部选最高分项 → 总分 100 → 四级（规则区间 0..100 全覆盖）
        var r = engine.score(chosen(new Object[][]{
                {"D1-1", "全覆盖"}, {"D1-2", "高于60%"}, {"D1-3", "完备"}, {"D1-4", "专职"},
                {"D2-1", "与业务打通"}, {"D2-2", "全面使用"}, {"D2-3", "全流程"}, {"D2-4", "系统化"}, {"D2-5", "成熟运营"},
                {"D3-1", "高于50%"}, {"D3-2", "与设备联动"}, {"D3-3", "与生产打通"}, {"D3-4", "全过程追溯"}, {"D3-5", "实时看板"},
                {"D4-1", "主数据打通"}, {"D4-2", "自动定期"}, {"D4-3", "较完善"}, {"D4-4", "支撑决策"}}));
        assertEquals(100, r.total());
        assertEquals("四级", r.level());
    }
}
