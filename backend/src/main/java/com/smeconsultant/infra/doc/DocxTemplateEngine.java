package com.smeconsultant.infra.doc;

import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * docx 模板引擎：${key} 占位符替换（段落 + 表格单元格），跨 run 合并后替换。
 */
@Component
public class DocxTemplateEngine {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\$\\{([^}]+)}");

    public byte[] render(byte[] templateBytes, Map<String, String> vars) throws IOException {
        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(templateBytes))) {
            for (XWPFParagraph p : doc.getParagraphs()) {
                replaceInParagraph(p, vars);
            }
            for (XWPFTable t : doc.getTables()) {
                for (XWPFTableRow row : t.getRows()) {
                    for (XWPFTableCell cell : row.getTableCells()) {
                        for (XWPFParagraph p : cell.getParagraphs()) {
                            replaceInParagraph(p, vars);
                        }
                    }
                }
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            doc.write(out);
            return out.toByteArray();
        }
    }

    private void replaceInParagraph(XWPFParagraph p, Map<String, String> vars) {
        String text = p.getText();
        if (text == null || !text.contains("${")) {
            return;
        }
        Map<Integer, String> replacements = new HashMap<>();
        Matcher m = PLACEHOLDER.matcher(text);
        boolean found = false;
        while (m.find()) {
            String key = m.group(1);
            String val = vars.get(key);
            if (val != null) {
                replacements.put(m.start(), val);
                found = true;
            }
        }
        if (!found) {
            return;
        }
        // 简化策略：将整段文本合并到第一个 run，其余 run 清空（模板段落样式保留）
        StringBuilder sb = new StringBuilder();
        Matcher m2 = PLACEHOLDER.matcher(text);
        int last = 0;
        while (m2.find()) {
            sb.append(text, last, m2.start());
            String val = vars.get(m2.group(1));
            sb.append(val != null ? val : m2.group(0));
            last = m2.end();
        }
        sb.append(text.substring(last));
        for (int i = 0; i < p.getRuns().size(); i++) {
            XWPFRun r = p.getRuns().get(i);
            if (i == 0) {
                r.setText(sb.toString(), 0);
            } else {
                r.setText("", 0);
            }
        }
    }

    /** 检查渲染结果是否残留未替换占位符。 */
    public static boolean hasResidualPlaceholder(byte[] docxBytes) throws IOException {
        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(docxBytes))) {
            for (XWPFParagraph p : doc.getParagraphs()) {
                if (p.getText() != null && PLACEHOLDER.matcher(p.getText()).find()) {
                    return true;
                }
            }
            for (XWPFTable t : doc.getTables()) {
                for (XWPFTableRow row : t.getRows()) {
                    for (XWPFTableCell cell : row.getTableCells()) {
                        for (XWPFParagraph p : cell.getParagraphs()) {
                            if (p.getText() != null && PLACEHOLDER.matcher(p.getText()).find()) {
                                return true;
                            }
                        }
                    }
                }
            }
        }
        return false;
    }
}
