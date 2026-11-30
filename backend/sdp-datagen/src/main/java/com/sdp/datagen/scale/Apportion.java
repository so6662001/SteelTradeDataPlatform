package com.sdp.datagen.scale;

import java.util.Arrays;
import java.util.Comparator;

/**
 * 按比例把一个整数分成几份，每份都是整数，加起来正好等于总数（最大余数法）。
 * 比如 200 家企业按 70%、25%、5% 分是 140、50、10；7 家按同样的比例分是 5、2、0。
 */
public final class Apportion {

    private Apportion() {
    }

    /**
     * @param total   总数，不能是负数
     * @param weights 各份的比例，不能是负数，至少有一个大于 0
     * @return 各份的数，顺序和 weights 一样
     */
    public static long[] split(long total, int... weights) {
        if (total < 0) {
            throw new IllegalArgumentException("总数不能是负数");
        }
        long weightSum = 0;
        for (int weight : weights) {
            if (weight < 0) {
                throw new IllegalArgumentException("比例不能是负数");
            }
            weightSum += weight;
        }
        if (weightSum == 0) {
            throw new IllegalArgumentException("至少要有一个大于 0 的比例");
        }
        long[] parts = new long[weights.length];
        long[] remainders = new long[weights.length];
        long assigned = 0;
        for (int i = 0; i < weights.length; i++) {
            parts[i] = total * weights[i] / weightSum;
            remainders[i] = total * weights[i] % weightSum;
            assigned += parts[i];
        }
        // 剩下的几个按余数从大到小补，余数一样的排前面的先得，结果只由输入决定
        Integer[] order = new Integer[weights.length];
        for (int i = 0; i < order.length; i++) {
            order[i] = i;
        }
        final long[] byRemainder = remainders;
        Arrays.sort(order, Comparator.comparingLong((Integer i) -> -byRemainder[i]).thenComparingInt(i -> i));
        for (int k = 0; assigned < total; k++, assigned++) {
            parts[order[k]]++;
        }
        return parts;
    }
}
