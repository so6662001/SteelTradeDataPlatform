package com.sdp.params;

import com.sdp.common.params.ChangeCheck;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

/**
 * “一起改”里检查其中一条变更和别的参数冲突不冲突时能看到的东西。
 *
 * <p>和单项变更只有一处不同：同一张变更单里别的参数，按这张单子上它的新值算（几条在同一个事务里一起生效，
 * 读参数的一方看不到“一条生效了、另一条还没有”的时刻）。没有放进变更单的参数照旧：现行的取值和在途的变更都看得到，
 * 两个都要满足，也就是按更严的一个比。约束一条也不少查。
 */
final class ParamPairCheck implements ChangeCheck {

    private final String objectKey;
    private final Map<String, String> sheet;
    private final Function<String, Optional<String>> current;
    private final Function<String, Optional<String>> inFlight;

    /**
     * @param objectKey 查的是变更单上的哪一项
     * @param sheet     变更单上各项的新值（对象键到新值），含 objectKey 自己
     * @param current   没有放进变更单的参数此刻生效的取值（没有生效过的是默认值）
     * @param inFlight  没有放进变更单的参数在途的变更后的取值；没有在途的变更时为空
     */
    ParamPairCheck(String objectKey, Map<String, String> sheet, Function<String, Optional<String>> current,
            Function<String, Optional<String>> inFlight) {
        if (!sheet.containsKey(objectKey)) {
            throw new IllegalArgumentException("查的那一项要在变更单上");
        }
        this.objectKey = objectKey;
        this.sheet = Map.copyOf(sheet);
        this.current = current;
        this.inFlight = inFlight;
    }

    @Override
    public String objectKey() {
        return objectKey;
    }

    @Override
    public String newValue() {
        return sheet.get(objectKey);
    }

    @Override
    public Optional<String> currentOf(String otherObjectKey) {
        String onSheet = sheet.get(otherObjectKey);
        return onSheet != null ? Optional.of(onSheet) : current.apply(otherObjectKey);
    }

    @Override
    public Optional<String> inFlightOf(String otherObjectKey) {
        // 变更单上的参数在途的变更只可能是这张单子里的那一条，它的取值已经算在 currentOf 里了
        return sheet.containsKey(otherObjectKey) ? Optional.empty() : inFlight.apply(otherObjectKey);
    }
}
