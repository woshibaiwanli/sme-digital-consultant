package com.smeconsultant.knowledge;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 轻量 BM25 检索（纯函数，无状态，便于单测与复用）：
 * <ul>
 *   <li>中文按"字符二元组（bigram）"切词，英文/数字按小写单词切词；</li>
 *   <li>score = Σ idf(t) * tf*(k1+1)/(tf + k1*(1-b+b*dl/avgdl))；</li>
 *   <li>snippet 取命中词附近窗口，便于前端展示与智能体引用。</li>
 * </ul>
 * 切块来源为真实数据库（kb_chunk），本类只负责打分与摘录。
 */
public final class KnowledgeRetriever {

    private KnowledgeRetriever() {}

    public record Candidate(long chunkId, long documentId, String title, String category,
                            int seq, String content) {}

    public record Scored(Candidate candidate, double score, String snippet) {}

    /** 查询词 → 词项集合（有序去重）。 */
    public static List<String> tokenize(String text) {
        List<String> out = new ArrayList<>();
        if (text == null) {
            return out;
        }
        String lower = text.toLowerCase();
        // 英文/数字词
        for (String w : lower.split("[^a-z0-9]+")) {
            if (w.length() >= 2) {
                out.add(w);
            }
        }
        // 中文 bigram
        StringBuilder han = new StringBuilder();
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            if (c >= 0x4e00 && c <= 0x9fff) {
                han.append(c);
            } else {
                addBigrams(han, out);
            }
        }
        addBigrams(han, out);
        // 去重保持顺序
        Map<String, Boolean> seen = new LinkedHashMap<>();
        for (String t : out) {
            seen.putIfAbsent(t, true);
        }
        return new ArrayList<>(seen.keySet());
    }

    private static void addBigrams(StringBuilder han, List<String> out) {
        if (han.length() == 1) {
            out.add(han.toString());
        } else {
            for (int i = 0; i + 1 < han.length(); i++) {
                out.add(han.substring(i, i + 2));
            }
        }
        han.setLength(0);
    }

    /**
     * 对候选集做 BM25 打分并返回 topK（score>0）。
     */
    public static List<Scored> rank(List<Candidate> candidates, String query, int topK) {
        List<String> terms = tokenize(query);
        if (terms.isEmpty() || candidates == null || candidates.isEmpty()) {
            return List.of();
        }
        int n = candidates.size();
        List<List<String>> chunkTokens = new ArrayList<>(n);
        double totalLen = 0;
        for (Candidate c : candidates) {
            List<String> toks = tokenize(c.content());
            chunkTokens.add(toks);
            totalLen += toks.size();
        }
        double avgLen = totalLen / n;
        final double K1 = 1.2, B = 0.75; // BM25 标准参数

        // 文档频率
        Map<String, Integer> df = new LinkedHashMap<>();
        for (List<String> toks : chunkTokens) {
            Map<String, Boolean> once = new LinkedHashMap<>();
            for (String t : toks) {
                once.putIfAbsent(t, true);
            }
            for (String t : once.keySet()) {
                if (terms.contains(t)) {
                    df.merge(t, 1, Integer::sum);
                }
            }
        }

        List<Scored> scored = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            List<String> toks = chunkTokens.get(i);
            if (toks.isEmpty()) {
                continue;
            }
            double dl = toks.size();
            double score = 0;
            for (String t : terms) {
                int tf = 0;
                for (String x : toks) {
                    if (x.equals(t)) {
                        tf++;
                    }
                }
                if (tf == 0) {
                    continue;
                }
                int d = df.getOrDefault(t, 0);
                double idf = Math.log(1.0 + (n - d + 0.5) / (d + 0.5));
                score += idf * (tf * (K1 + 1)) / (tf + K1 * (1 - B + B * dl / Math.max(avgLen, 1e-6)));
            }
            if (score > 0) {
                scored.add(new Scored(candidates.get(i), score, snippet(candidates.get(i).content(), terms)));
            }
        }
        scored.sort((a, b2) -> Double.compare(b2.score(), a.score()));
        return scored.size() > topK ? scored.subList(0, topK) : scored;
    }

    /** 取命中词附近窗口作为摘要。 */
    public static String snippet(String content, List<String> terms) {
        if (content == null) {
            return "";
        }
        int pos = -1;
        String lower = content.toLowerCase();
        for (String t : terms) {
            int i = lower.indexOf(t);
            if (i >= 0 && (pos < 0 || i < pos)) {
                pos = i;
            }
        }
        if (content.length() <= 160) {
            return content;
        }
        int start = pos < 0 ? 0 : Math.max(0, pos - 60);
        int end = Math.min(content.length(), start + 160);
        return (start > 0 ? "…" : "") + content.substring(start, end) + (end < content.length() ? "…" : "");
    }
}
