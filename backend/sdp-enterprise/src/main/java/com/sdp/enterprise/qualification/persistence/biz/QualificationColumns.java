package com.sdp.enterprise.qualification.persistence.biz;

import com.sdp.enterprise.qualification.ReviewCheck;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 一列里放多个值时怎么拼、怎么拆：标识和编码用逗号分开，人填的名称一行一个。
 */
final class QualificationColumns {

    private QualificationColumns() {
    }

    static String ids(Collection<Long> ids) {
        return ids == null ? "" : ids.stream().map(String::valueOf).collect(Collectors.joining(","));
    }

    static List<Long> ids(String joined) {
        if (joined == null || joined.isEmpty()) {
            return List.of();
        }
        return Arrays.stream(joined.split(",")).map(Long::valueOf).toList();
    }

    static String codes(Collection<String> codes) {
        return codes == null ? "" : String.join(",", codes);
    }

    static List<String> codes(String joined) {
        if (joined == null || joined.isEmpty()) {
            return List.of();
        }
        return List.of(joined.split(","));
    }

    /** 人填的名称一行一个；一个都没有存 null。 */
    static String lines(Collection<String> lines) {
        return lines == null || lines.isEmpty() ? null : String.join("\n", lines);
    }

    static List<String> lines(String joined) {
        if (joined == null || joined.isEmpty()) {
            return List.of();
        }
        return List.of(joined.split("\n"));
    }

    /** 四项审核内容的结论：“编码=1或0”用逗号分开；一项都没有存 null。 */
    static String checks(Map<ReviewCheck, Boolean> checks) {
        if (checks == null || checks.isEmpty()) {
            return null;
        }
        List<String> parts = new ArrayList<>();
        for (ReviewCheck check : ReviewCheck.values()) {
            if (checks.containsKey(check)) {
                parts.add(check.name() + "=" + (Boolean.TRUE.equals(checks.get(check)) ? "1" : "0"));
            }
        }
        return String.join(",", parts);
    }

    static Map<ReviewCheck, Boolean> checks(String joined) {
        Map<ReviewCheck, Boolean> checks = new EnumMap<>(ReviewCheck.class);
        if (joined == null || joined.isEmpty()) {
            return checks;
        }
        for (String part : joined.split(",")) {
            int at = part.indexOf('=');
            checks.put(ReviewCheck.valueOf(part.substring(0, at)), "1".equals(part.substring(at + 1)));
        }
        return checks;
    }

    /** n 个问号，逗号分开。 */
    static String marks(int count) {
        return "?, ".repeat(count - 1) + "?";
    }
}
