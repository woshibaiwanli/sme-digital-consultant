package com.smeconsultant.knowledge;

import java.util.ArrayList;
import java.util.List;

/**
 * 文本切块：按段落聚合到 maxChars 以内，超长段落做带重叠的滑窗切分。确定性、可单测。
 */
public final class TextChunker {

    private TextChunker() {}

    public static List<String> chunk(String raw, int maxChars, int overlap) {
        if (raw == null) {
            return List.of();
        }
        String text = raw.replace("\r\n", "\n").replace('\r', '\n').trim();
        if (text.isEmpty()) {
            return List.of();
        }
        int max = Math.max(100, maxChars);
        int ov = Math.max(0, Math.min(overlap, max / 2));

        List<String> paragraphs = new ArrayList<>();
        for (String p : text.split("\n+")) {
            String t = p.trim();
            if (!t.isEmpty()) {
                paragraphs.add(t);
            }
        }

        List<String> chunks = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (String p : paragraphs) {
            if (p.length() > max) {
                // 先冲刷当前缓冲
                if (!cur.isEmpty()) {
                    chunks.add(cur.toString());
                    cur.setLength(0);
                }
                // 超长段落滑窗切分
                int start = 0;
                while (start < p.length()) {
                    int end = Math.min(p.length(), start + max);
                    chunks.add(p.substring(start, end));
                    if (end == p.length()) {
                        break;
                    }
                    start = end - ov;
                }
                continue;
            }
            if (cur.length() + p.length() + 1 > max && !cur.isEmpty()) {
                chunks.add(cur.toString());
                cur.setLength(0);
            }
            if (!cur.isEmpty()) {
                cur.append('\n');
            }
            cur.append(p);
        }
        if (!cur.isEmpty()) {
            chunks.add(cur.toString());
        }
        return chunks;
    }
}
