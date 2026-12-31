package com.smeconsultant.infra.doc;

import com.smeconsultant.config.AppProperties;
import org.springframework.stereotype.Component;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 评分规则加载（templates/scoring/rules-v1.yaml 为唯一事实来源）。
 * G2：规则版本号随得分记录与生成快照落库。
 */
@Component
public class ScoringRules {

    private final Path rulesFile;
    private volatile Map<String, Object> cache;

    public ScoringRules(AppProperties props) {
        this.rulesFile = Path.of(props.templatesDir(), "scoring", "rules-v1.yaml");
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> load() {
        Map<String, Object> c = cache;
        if (c == null) {
            synchronized (this) {
                if (cache == null) {
                    Yaml yaml = new Yaml();
                    try (InputStream in = Files.newInputStream(rulesFile)) {
                        cache = yaml.load(in);
                    } catch (IOException e) {
                        throw new UncheckedIOException("无法读取评分规则: " + rulesFile, e);
                    }
                }
                c = cache;
            }
        }
        return c;
    }

    public String version() {
        return String.valueOf(load().get("version"));
    }

    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> dimensions() {
        return (List<Map<String, Object>>) load().get("dimensions");
    }

    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> levels() {
        return (List<Map<String, Object>>) load().get("levels");
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> solutionSection() {
        return (Map<String, Object>) load().get("solution");
    }

    /** 题目 code → 该题全部合法选项 label。 */
    public Map<String, List<String>> optionLabels() {
        Map<String, List<String>> map = new LinkedHashMap<>();
        for (Map<String, Object> dim : dimensions()) {
            List<Map<String, Object>> qs = (List<Map<String, Object>>) dim.get("questions");
            for (Map<String, Object> q : qs) {
                String code = String.valueOf(q.get("code"));
                List<String> labels = new ArrayList<>();
                for (Map<String, Object> opt : (List<Map<String, Object>>) q.get("options")) {
                    labels.add(String.valueOf(opt.get("label")));
                }
                map.put(code, labels);
            }
        }
        return map;
    }

    /** 题目 code → 题干。 */
    public Map<String, String> topics() {
        Map<String, String> map = new LinkedHashMap<>();
        for (Map<String, Object> dim : dimensions()) {
            for (Map<String, Object> q : (List<Map<String, Object>>) dim.get("questions")) {
                map.put(String.valueOf(q.get("code")), String.valueOf(q.get("topic")));
            }
        }
        return map;
    }

    /** 选项 label → 分值（题目 code 维度）。 */
    @SuppressWarnings("unchecked")
    public Map<String, Map<String, Integer>> optionScores() {
        Map<String, Map<String, Integer>> map = new LinkedHashMap<>();
        for (Map<String, Object> dim : dimensions()) {
            for (Map<String, Object> q : (List<Map<String, Object>>) dim.get("questions")) {
                String code = String.valueOf(q.get("code"));
                Map<String, Integer> s = new LinkedHashMap<>();
                for (Map<String, Object> opt : (List<Map<String, Object>>) q.get("options")) {
                    s.put(String.valueOf(opt.get("label")), ((Number) opt.get("score")).intValue());
                }
                map.put(code, s);
            }
        }
        return map;
    }

    /** 总分 → 等级（区间含边界）。 */
    public String levelOf(int total) {
        for (Map<String, Object> lv : levels()) {
            int min = ((Number) lv.get("min")).intValue();
            int max = ((Number) lv.get("max")).intValue();
            if (total >= min && total <= max) {
                return String.valueOf(lv.get("name"));
            }
        }
        return null;
    }

    /** 方案勾选标签 → key。 */
    public Map<String, String> checkboxKeys() {
        Map<String, String> map = new LinkedHashMap<>();
        for (Map<String, Object> c : (List<Map<String, Object>>) solutionSection().get("checkboxes")) {
            map.put(String.valueOf(c.get("label")), String.valueOf(c.get("key")));
        }
        return map;
    }

    @SuppressWarnings("unchecked")
    public List<String> precedence() {
        return (List<String>) solutionSection().get("precedence");
    }

    @SuppressWarnings("unchecked")
    public Map<String, String> solutionTemplates() {
        return (Map<String, String>) solutionSection().get("templates");
    }
}
