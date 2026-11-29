package com.sdp.params;

import com.sdp.common.params.EffectiveContent;
import com.sdp.common.params.EffectiveParam;
import com.sdp.common.params.ParamDefinition;
import com.sdp.common.params.ParamSnapshot;
import com.sdp.common.params.PlatformParams;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 把 param_effective 里读出来的行拼成一套参数。
 */
final class ParamSnapshots {

    private ParamSnapshots() {
    }

    /**
     * 登记的每个参数：库里有生效的行就用它，没有就是登记的默认值（这个参数还没有生效过任何变更）。
     * 库里的值按现在的定义读不懂的（类型不对、超出范围），这个参数记成“读不懂”，取它的时候报错，
     * 不拿默认值顶替：默认值可能比库里那个值宽。库里多出来的、没有登记的编码不理会。
     */
    static ParamSnapshot build(List<EffectiveContent> rows, LocalDateTime loadedAt) {
        Map<String, EffectiveContent> byCode = new HashMap<>();
        for (EffectiveContent row : rows) {
            byCode.put(row.objectKey(), row);
        }
        Map<String, EffectiveParam> values = new LinkedHashMap<>();
        Map<String, String> unreadable = new LinkedHashMap<>();
        for (ParamDefinition definition : PlatformParams.all()) {
            EffectiveContent row = byCode.get(definition.code());
            if (row == null) {
                values.put(definition.code(),
                        new EffectiveParam(definition, definition.defaultValue(), 0, null, true));
                continue;
            }
            try {
                String value = definition.normalize(row.value());
                values.put(definition.code(),
                        new EffectiveParam(definition, value, row.versionNo(), row.effectiveFrom(), false));
            } catch (IllegalArgumentException e) {
                unreadable.put(definition.code(), "第 " + row.versionNo() + " 版的取值按现在的定义读不懂：" + e.getMessage());
            }
        }
        return new ParamSnapshot(values, unreadable, loadedAt);
    }
}
