package com.smeconsultant.infra.doc;

import com.smeconsultant.common.BizException;
import com.smeconsultant.common.ErrorCodes;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 评测调研表解析（按表头定位，不按固定 G/I/L 列；演示模板表头见 gen_xlsx.py HEADERS）。
 */
@Component
public class XlsxSurveyParser {

    public record ParseOutput(Map<String, String> chosen, List<String> systemsLabels,
                              Map<String, String> meta, List<String> errors) {}

    public ParseOutput parse(byte[] xlsx, ScoringRules rules) {
        Map<String, List<String>> optionLabels = rules.optionLabels();
        Map<String, String> topics = rules.topics();
        Map<String, String> checkboxKeys = rules.checkboxKeys();

        List<String> errors = new ArrayList<>();
        Map<String, String> chosen = new LinkedHashMap<>();
        List<String> systems = new ArrayList<>();
        Map<String, String> meta = new LinkedHashMap<>();

        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
            var sheet = wb.getSheet("评测表");
            if (sheet == null) {
                sheet = wb.getSheetAt(0);
            }
            // 表头行定位：包含 "指标编号" 的行
            int headerRow = -1;
            for (Row r : sheet) {
                for (Cell c : r) {
                    if (c.getCellType() == CellType.STRING && "指标编号".equals(c.getStringCellValue().trim())) {
                        headerRow = r.getRowNum();
                        break;
                    }
                }
                if (headerRow >= 0) break;
            }
            if (headerRow < 0) {
                throw new BizException(ErrorCodes.FILE_PARSE_FAILED, "未找到评测表表头（应包含“指标编号”列）");
            }
            Row head = sheet.getRow(headerRow);
            int colCode = findCol(head, "指标编号");
            int colOption = findCol(head, "选项");
            int colCheck = findCol(head, "勾选(√)");

            Map<String, Integer> seenCount = new LinkedHashMap<>();
            for (int i = headerRow + 1; i <= sheet.getLastRowNum(); i++) {
                Row r = sheet.getRow(i);
                if (r == null) continue;
                String code = str(r, colCode);
                String check = str(r, colCheck);
                if (code.isBlank()) continue;
                if (!"√".equals(check.trim())) continue;
                String label = str(r, colOption);
                if (label.isBlank()) {
                    errors.add(code + " 勾选行缺少选项标签");
                    continue;
                }
                if (seenCount.merge(code, 1, Integer::sum) > 1) {
                    errors.add(code + "（" + topics.getOrDefault(code, "") + "）勾选了多个选项");
                }
                chosen.put(code, label);
            }
            // 校验：每题必须且只能勾选一项，且为合法选项
            for (String code : optionLabels.keySet()) {
                String label = chosen.get(code);
                if (label == null) {
                    errors.add(code + "（" + topics.getOrDefault(code, "") + "）未勾选");
                } else if (!optionLabels.get(code).contains(label)) {
                    errors.add(code + " 勾选项“" + label + "”不在该题选项列表中");
                }
            }

            // 补充信息 sheet
            var extra = wb.getSheet("补充信息");
            if (extra != null) {
                for (Row r : extra) {
                    String k = str(r, 0);
                    String v = str(r, 1);
                    if ("企业名称".equals(k)) meta.put("name", v);
                    if ("调研日期".equals(k)) meta.put("surveyDate", v);
                    if ("填表人".equals(k)) meta.put("filler", v);
                }
                for (Row r : extra) {
                    String label = str(r, 0);
                    String mark = str(r, 1);
                    if (checkboxKeys.containsKey(label) && "√".equals(mark.trim())) {
                        systems.add(label);
                    }
                }
            }
        } catch (BizException e) {
            throw e;
        } catch (IOException e) {
            throw new BizException(ErrorCodes.FILE_PARSE_FAILED, "评测表解析失败，请确认文件为有效的 .xlsx 格式");
        }

        return new ParseOutput(chosen, systems, meta, errors);
    }

    private int findCol(Row head, String name) {
        for (Cell c : head) {
            if (c.getCellType() == CellType.STRING && name.equals(c.getStringCellValue().trim())) {
                return c.getColumnIndex();
            }
        }
        throw new BizException(ErrorCodes.FILE_PARSE_FAILED, "评测表缺少“" + name + "”表头列");
    }

    private String str(Row row, int col) {
        if (row == null || col < 0) return "";
        Cell c = row.getCell(col);
        if (c == null) return "";
        if (c.getCellType() == CellType.STRING) {
            return c.getStringCellValue().trim();
        }
        if (c.getCellType() == CellType.NUMERIC) {
            double d = c.getNumericCellValue();
            return d == Math.floor(d) ? String.valueOf((long) d) : String.valueOf(d);
        }
        return "";
    }
}
