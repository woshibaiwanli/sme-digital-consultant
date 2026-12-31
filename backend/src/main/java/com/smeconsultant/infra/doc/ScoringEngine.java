package com.smeconsultant.infra.doc;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 确定性评分引擎（G2：禁止模型算分）。
 */
@Component
public class ScoringEngine {

    private final ScoringRules rules;

    public ScoringEngine(ScoringRules rules) {
        this.rules = rules;
    }

    public record DimScore(String code, String name, int fullScore, int score) {}

    public record Result(int total, String level, List<DimScore> dims,
                         Map<String, String> chosen) {}

    /**
     * 按勾选 map（题目 code → 选项 label）计算总分与等级。
     * 调用方保证 code 均为合法题目、label 均为该题合法选项（不合法在解析阶段报错）。
     */
    public Result score(Map<String, String> chosen) {
        Map<String, Map<String, Integer>> scores = rules.optionScores();
        int total = 0;
        List<DimScore> dims = new ArrayList<>();
        for (Map<String, Object> dim : rules.dimensions()) {
            String dCode = String.valueOf(dim.get("code"));
            int full = ((Number) dim.get("fullScore")).intValue();
            int dScore = 0;
            for (Map<String, Object> q : castList(dim.get("questions"))) {
                String code = String.valueOf(q.get("code"));
                String label = chosen.get(code);
                if (label != null) {
                    Integer s = scores.get(code).get(label);
                    if (s != null) {
                        dScore += s;
                    }
                }
            }
            dims.add(new DimScore(dCode, String.valueOf(dim.get("name")), full, dScore));
            total += dScore;
        }
        String level = rules.levelOf(total);
        if (level == null) {
            throw new com.smeconsultant.common.BizException(
                    com.smeconsultant.common.ErrorCodes.SCORING_FAILED,
                    "得分 " + total + " 不在任何等级区间，请检查评分规则与勾选数据");
        }
        return new Result(total, level, dims, chosen);
    }

    /** 方案映射：勾选标签列表 → 模板 key（按 precedence 取第一个命中；确定性代码）。 */
    public String solutionKey(List<String> labels) {
        Map<String, String> checkboxKeys = rules.checkboxKeys();
        for (String p : rules.precedence()) {
            for (String label : labels) {
                String key = checkboxKeys.get(label);
                if (p.equals(key)) {
                    return p;
                }
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> castList(Object o) {
        return (List<Map<String, Object>>) o;
    }
}
