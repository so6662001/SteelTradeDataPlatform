package com.sdp.testsupport.guard;

import java.util.List;
import java.util.stream.Collectors;

/**
 * 一处违规。
 *
 * @param rule    违反的规则
 * @param where   在哪：文件、表或 SQL 的出处
 * @param message 具体是什么问题
 */
public record Violation(GuardRule rule, String where, String message) {

    @Override
    public String toString() {
        return "[" + rule.name() + "] " + where + "：" + message + "（规则：" + rule.description() + "）";
    }

    /** 有违规就失败，把每一处都列出来。 */
    public static void assertNone(List<Violation> violations) {
        if (!violations.isEmpty()) {
            throw new AssertionError("守卫检查没有通过，共 " + violations.size() + " 处。规则见 docs/dev/architecture.md 第 3.3、3.4 节：\n"
                    + violations.stream().map(Violation::toString).collect(Collectors.joining("\n")));
        }
    }
}
