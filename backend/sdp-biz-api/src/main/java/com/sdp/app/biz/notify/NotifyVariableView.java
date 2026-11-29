package com.sdp.app.biz.notify;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.sdp.common.notify.NotifyVariable;
import com.sdp.common.notify.NotifyVariableType;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.List;

/**
 * 通知事件的一个变量（契约的 NotifyVariable）。
 *
 * @param name    变量名，模板里写成 {name}
 * @param label   这个变量是什么
 * @param type    类型
 * @param allowed 类型是固定的几个词之一时，可以取的词；别的类型不返回
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record NotifyVariableView(
        @Schema(requiredMode = RequiredMode.REQUIRED) String name,
        @Schema(requiredMode = RequiredMode.REQUIRED) String label,
        @Schema(requiredMode = RequiredMode.REQUIRED) NotifyVariableType type,
        List<String> allowed) {

    static NotifyVariableView of(NotifyVariable variable) {
        return new NotifyVariableView(variable.name(), variable.label(), variable.type(),
                variable.type() == NotifyVariableType.WORD ? List.copyOf(variable.allowed()) : null);
    }
}
