package com.sdp.common.notify;

import java.util.List;

/**
 * 通知事件的一个变量。事件登记了哪些变量，发布时就要正好给这些，模板里也只能用这些。
 *
 * @param name    变量名，模板里写成 {名字}
 * @param label   给配置模板的人看的说明
 * @param type    类型
 * @param allowed 状态词的全部取值；别的类型为空
 */
public record NotifyVariable(String name, String label, NotifyVariableType type, List<String> allowed) {

    public NotifyVariable {
        if (name == null || !name.matches("[a-z][A-Za-z0-9]{0,31}")) {
            throw new IllegalArgumentException("变量名要以小写字母开头，只有字母和数字，最长 32 个字符");
        }
        if (label == null || label.isBlank() || type == null) {
            throw new IllegalArgumentException("变量要有说明和类型");
        }
        allowed = allowed == null ? List.of() : List.copyOf(allowed);
        if ((type == NotifyVariableType.WORD) == allowed.isEmpty()) {
            throw new IllegalArgumentException("状态词要登记全部取值，别的类型不登记取值");
        }
    }

    public static NotifyVariable word(String name, String label, String... allowed) {
        return new NotifyVariable(name, label, NotifyVariableType.WORD, List.of(allowed));
    }

    public static NotifyVariable named(String name, String label) {
        return new NotifyVariable(name, label, NotifyVariableType.NAME, List.of());
    }

    public static NotifyVariable ref(String name, String label) {
        return new NotifyVariable(name, label, NotifyVariableType.CODE, List.of());
    }

    public static NotifyVariable date(String name, String label) {
        return new NotifyVariable(name, label, NotifyVariableType.DATE, List.of());
    }

    public static NotifyVariable days(String name, String label) {
        return new NotifyVariable(name, label, NotifyVariableType.DAYS, List.of());
    }
}
