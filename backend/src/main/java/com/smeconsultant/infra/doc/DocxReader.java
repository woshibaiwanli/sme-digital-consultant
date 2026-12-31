package com.smeconsultant.infra.doc;

import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * docx 读取：初筛调研表解析（标签 → 原始值），并把 ☑ 勾选项归一。
 */
@Component
public class DocxReader {

    /** 表格 label→value（两列布局）。 */
    public Map<String, String> readLabelValuePairs(byte[] docx) throws IOException {
        Map<String, String> map = new LinkedHashMap<>();
        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(docx))) {
            for (XWPFTable t : doc.getTables()) {
                for (XWPFTableRow row : t.getRows()) {
                    List<XWPFTableCell> cells = row.getTableCells();
                    if (cells.size() >= 2) {
                        String label = cells.get(0).getText().trim();
                        String value = cells.get(1).getText().trim();
                        if (!label.isEmpty()) {
                            map.putIfAbsent(label, value);
                        }
                    }
                }
            }
        }
        return map;
    }

    /** 指定关键词之后的第一个正文段落（如 数字化基础简述）。 */
    public String paragraphAfter(byte[] docx, String keyword) throws IOException {
        boolean hit = false;
        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(docx))) {
            for (XWPFParagraph p : doc.getParagraphs()) {
                String text = p.getText() == null ? "" : p.getText().trim();
                if (hit && !text.isEmpty()) {
                    return text;
                }
                if (text.contains(keyword)) {
                    hit = true;
                }
            }
        }
        return "";
    }

    /** 全文段落（AI 助手报告修改用）。 */
    public List<String> paragraphs(byte[] docx) throws IOException {
        List<String> list = new ArrayList<>();
        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(docx))) {
            for (XWPFParagraph p : doc.getParagraphs()) {
                String text = p.getText();
                if (text != null && !text.isBlank()) {
                    list.add(text);
                }
            }
        }
        return list;
    }

    /**
     * 勾选框值解析：形如 "☑ 全覆盖  ☐ 部分…  ☐ 未覆盖"。
     * 返回选中的选项标签；勾选符号缺失时返回 null。
     */
    public static String checkedOption(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String[] parts = raw.split("☐");
        for (String part : parts) {
            String seg = part.trim();
            if (seg.startsWith("☑")) {
                String label = seg.substring(1).trim();
                int cut = label.indexOf("  ");
                if (cut > 0) {
                    label = label.substring(0, cut).trim();
                }
                return label.isEmpty() ? null : label;
            }
        }
        // 兼容直接填写了选项文本的情况
        String t = raw.trim();
        if (!t.contains("☐") && !t.contains("☑") && !t.isEmpty()) {
            return t;
        }
        return null;
    }
}
