package com.sdp.common.audit;

import java.util.Iterator;
import java.util.Map;

/**
 * 审计内容的文字处理：限长、写成 JSON。只在本包里用。
 */
final class AuditText {

    private AuditText() {
    }

    /** 去掉首尾空白；超过长度的截断，末尾换成省略号，让人看得出被截过。null 当空串。 */
    static String limit(String value, int max) {
        if (value == null) {
            return "";
        }
        String trimmed = value.strip();
        if (trimmed.length() <= max) {
            return trimmed;
        }
        int cut = max - 1;
        if (Character.isHighSurrogate(trimmed.charAt(cut - 1))) {
            // 不把一个占两个 char 的字切成两半
            cut--;
        }
        return trimmed.substring(0, cut) + "…";
    }

    /** 把“名字到文字”的映射写成 JSON 对象，顺序照映射本身的顺序。 */
    static String toJson(Map<String, String> entries) {
        StringBuilder json = new StringBuilder(64).append('{');
        Iterator<Map.Entry<String, String>> iterator = entries.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<String, String> entry = iterator.next();
            quote(json, entry.getKey()).append(':');
            quote(json, entry.getValue());
            if (iterator.hasNext()) {
                json.append(',');
            }
        }
        return json.append('}').toString();
    }

    static StringBuilder quote(StringBuilder json, String text) {
        json.append('"');
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '"' -> json.append("\\\"");
                case '\\' -> json.append("\\\\");
                case '\n' -> json.append("\\n");
                case '\r' -> json.append("\\r");
                case '\t' -> json.append("\\t");
                default -> {
                    if (c < 0x20) {
                        json.append(String.format("\\u%04x", (int) c));
                    } else {
                        json.append(c);
                    }
                }
            }
        }
        return json.append('"');
    }
}
