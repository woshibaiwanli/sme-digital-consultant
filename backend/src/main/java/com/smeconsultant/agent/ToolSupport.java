package com.smeconsultant.agent;

import com.smeconsultant.common.BizException;
import com.smeconsultant.common.ErrorCodes;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * 工具参数解析辅助：模型输出（LLM 生成的 JSON）里的数字可能是字符串、数组可能是单值，
 * 统一在这里宽松解析，失败时给出中文可读原因（模型可据此修正参数重试）。
 */
public final class ToolSupport {

    private ToolSupport() {}

    public static String str(Map<String, Object> args, String key) {
        Object v = args.get(key);
        return v == null ? null : String.valueOf(v).trim();
    }

    public static String strOr(Map<String, Object> args, String key, String def) {
        String s = str(args, key);
        return (s == null || s.isEmpty()) ? def : s;
    }

    public static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    public static Long longOrNull(Map<String, Object> args, String key) {
        Object v = args.get(key);
        if (v == null) return null;
        if (v instanceof Number n) return n.longValue();
        String s = String.valueOf(v).trim();
        if (s.isEmpty()) return null;
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public static long reqLong(Map<String, Object> args, String key, String label) {
        Long v = longOrNull(args, key);
        if (v == null) {
            throw new BizException(ErrorCodes.PARAM_INVALID, "缺少或非法的参数 " + key + "（" + label + "）");
        }
        return v;
    }

    public static Integer intOrNull(Map<String, Object> args, String key) {
        Object v = args.get(key);
        if (v == null) return null;
        if (v instanceof Number n) return n.intValue();
        try {
            return Integer.parseInt(String.valueOf(v).trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public static boolean boolArg(Map<String, Object> args, String key) {
        Object v = args.get(key);
        if (v instanceof Boolean b) return b;
        return v != null && "true".equalsIgnoreCase(String.valueOf(v).trim());
    }

    /** 接受数组、单值或逗号分隔字符串，解析为整数列表。 */
    public static List<Long> longList(Map<String, Object> args, String key) {
        Object v = args.get(key);
        List<Long> out = new ArrayList<>();
        if (v == null) return out;
        if (v instanceof Collection<?> c) {
            for (Object o : c) {
                Long n = toLong(o);
                if (n != null) out.add(n);
            }
            return out;
        }
        String s = String.valueOf(v).trim();
        if (s.startsWith("[") && s.endsWith("]")) {
            s = s.substring(1, s.length() - 1);
        }
        for (String part : s.split("[,，\\s]+")) {
            Long n = toLong(part);
            if (n != null) out.add(n);
        }
        return out;
    }

    private static Long toLong(Object o) {
        if (o == null) return null;
        if (o instanceof Number n) return n.longValue();
        String s = String.valueOf(o).trim();
        if (s.isEmpty()) return null;
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> mapArg(Map<String, Object> args, String key) {
        Object v = args.get(key);
        if (v instanceof Map<?, ?> m) {
            return (Map<String, Object>) m;
        }
        return null;
    }

    public static String statusLabel(String status) {
        if (status == null) return "未知";
        return switch (status) {
            case "TO_SCREENING" -> "待初筛";
            case "TO_INTERVIEW" -> "待诊断";
            case "TO_SOLUTION" -> "待出方案";
            case "TO_DECLARATION" -> "待出申报书";
            case "DECLARED" -> "已出申报书";
            default -> status;
        };
    }

    public static String conclusionLabel(String c) {
        if (c == null) return "未填写";
        return switch (c) {
            case "INTERVIEW" -> "约深度访谈";
            case "PASS_ON" -> "暂不跟进";
            default -> c;
        };
    }
}
