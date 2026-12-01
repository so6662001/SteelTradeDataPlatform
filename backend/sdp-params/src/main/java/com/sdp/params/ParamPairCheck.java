package com.sdp.params;

import com.sdp.common.params.ChangeCheck;
import java.util.Optional;
import java.util.function.Function;

/**
 * “两项一起改”里检查其中一条变更和别的参数冲突不冲突时能看到的东西。
 *
 * <p>和单项变更只有一处不同：同一张变更单里的另一个参数，按这张单子上它的新值算（两条在同一个事务里一起生效，
 * 读参数的一方看不到“一条生效了、另一条还没有”的时刻）。别的参数照旧：现行的取值和在途的变更都看得到，
 * 约束一条也不少查。
 */
final class ParamPairCheck implements ChangeCheck {

    private final String objectKey;
    private final String newValue;
    private final String partnerKey;
    private final String partnerNewValue;
    private final Function<String, Optional<String>> current;
    private final Function<String, Optional<String>> inFlight;

    /**
     * @param current  别的参数此刻生效的取值（没有生效过的是默认值）
     * @param inFlight 别的参数在途的变更后的取值；没有在途的变更时为空
     */
    ParamPairCheck(String objectKey, String newValue, String partnerKey, String partnerNewValue,
            Function<String, Optional<String>> current, Function<String, Optional<String>> inFlight) {
        this.objectKey = objectKey;
        this.newValue = newValue;
        this.partnerKey = partnerKey;
        this.partnerNewValue = partnerNewValue;
        this.current = current;
        this.inFlight = inFlight;
    }

    @Override
    public String objectKey() {
        return objectKey;
    }

    @Override
    public String newValue() {
        return newValue;
    }

    @Override
    public Optional<String> currentOf(String otherObjectKey) {
        return partnerKey.equals(otherObjectKey) ? Optional.of(partnerNewValue) : current.apply(otherObjectKey);
    }

    @Override
    public Optional<String> inFlightOf(String otherObjectKey) {
        // 另一个参数在途的变更只可能是同一张变更单里的那一条，它的取值已经算在 currentOf 里了
        return partnerKey.equals(otherObjectKey) ? Optional.empty() : inFlight.apply(otherObjectKey);
    }
}
