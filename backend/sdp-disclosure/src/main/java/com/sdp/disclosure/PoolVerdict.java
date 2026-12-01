package com.sdp.disclosure;

/**
 * 数据池（或者某个资格大类的品类有效池）够不够最小规模。
 *
 * <p>不够时可以告诉厂家差多少家（FL-08、PRD 08 第 2.3 节）：池里有几家是厂家自己选的，不是下游的数据。
 *
 * @param sufficient 有效企业数不少于 N_min
 * @param shortfall  还差几家；够的时候是 0
 */
public record PoolVerdict(boolean sufficient, int shortfall) {

    public PoolVerdict {
        if (shortfall < 0 || sufficient != (shortfall == 0)) {
            throw new IllegalArgumentException("够不够和差几家对不上");
        }
    }
}
