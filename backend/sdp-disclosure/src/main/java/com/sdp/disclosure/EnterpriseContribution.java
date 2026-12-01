package com.sdp.disclosure;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * 一家企业在一个单元格、一个度量上的贡献，也就是两级聚合第一级（按“单元格 + 企业”汇总）的一行。
 *
 * <p>数值用精确的十进制，不用浮点。可以是负数（退货冲红后净额为负）。
 *
 * @param enterpriseId 企业标识
 * @param amount       这家企业的净贡献
 */
public record EnterpriseContribution(long enterpriseId, BigDecimal amount) {

    public EnterpriseContribution {
        Objects.requireNonNull(amount, "贡献的数值不能为空");
    }

    /** 单家企业的数量不进日志，所以不带出数值。 */
    @Override
    public String toString() {
        return "EnterpriseContribution[已隐去]";
    }
}
