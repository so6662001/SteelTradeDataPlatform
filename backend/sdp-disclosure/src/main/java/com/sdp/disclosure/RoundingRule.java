package com.sdp.disclosure;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * 展示时的取整：取到某个单位的整数倍。吨位取整到 1 吨就是单位为 1，均价取整到 10 元/吨就是单位为 10，
 * 数量按品名配置的精度（比如 0.1）就是单位为 0.1。
 *
 * <p>取整只在展示这一步做，判定用的是没取整的数。正好在两个整数倍中间的，往绝对值大的一边取（四舍五入）：
 * PRD 只写了“取整到 1 吨”，没有写中间值怎么取〔自行决定〕。
 *
 * @param step 取整的单位，大于零
 */
public record RoundingRule(BigDecimal step) {

    public RoundingRule {
        Objects.requireNonNull(step, "取整的单位不能为空");
        if (step.signum() <= 0) {
            throw new IllegalArgumentException("取整的单位要大于零");
        }
    }

    /**
     * @param step 取整的单位，写成十进制数的文字，比如参数中心里吨位修约的取值 "1"、"10"、"100"
     */
    public static RoundingRule ofStep(String step) {
        Objects.requireNonNull(step, "取整的单位不能为空");
        try {
            return new RoundingRule(new BigDecimal(step.trim()));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("取整的单位不是一个数：" + step, e);
        }
    }

    public BigDecimal round(BigDecimal value) {
        Objects.requireNonNull(value, "要取整的数不能为空");
        BigDecimal rounded = value.divide(step, 0, RoundingMode.HALF_UP).multiply(step);
        return rounded.scale() < 0 ? rounded.setScale(0) : rounded;
    }
}
