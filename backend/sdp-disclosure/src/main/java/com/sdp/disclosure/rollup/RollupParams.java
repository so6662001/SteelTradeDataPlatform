package com.sdp.disclosure.rollup;

import com.sdp.disclosure.DisclosureParams;
import java.util.Objects;

/**
 * 合并上卷要用的门槛：披露门槛原样用 {@link DisclosureParams}，另加“上卷保留成员数”。
 *
 * <p>“上卷保留成员数”PRD 还没有给值（待确认 N-50），参数中心也还没有登记，所以这里没有默认值，
 * 由调用方传进来；原型的示例值是 2。
 *
 * @param disclosure           披露门槛，一次查询从头到尾用同一份
 * @param minStandaloneMembers 上卷保留成员数：合并以后还能单独显示的成员少于它，整组上卷（PV-82 第 3 步）
 */
public record RollupParams(DisclosureParams disclosure, int minStandaloneMembers) {

    public RollupParams {
        Objects.requireNonNull(disclosure, "披露门槛不能为空");
        if (minStandaloneMembers < 1) {
            throw new IllegalArgumentException("上卷保留成员数不能小于 1：一个能单独显示的成员都不剩时只能上卷");
        }
    }
}
