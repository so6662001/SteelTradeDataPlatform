package com.sdp.datagen.core;

import java.nio.charset.StandardCharsets;

/**
 * 可重现的“随机数”：每个数只由（种子，用途，第几个，第几项）决定，不依赖调用的先后。
 * 所以先造哪家企业、分几个线程造、断了以后从哪里接着造，造出来的数据都一样。
 *
 * <p>没有内部状态，可以多个线程一起用。算法是固定的整数混合（SplitMix64 的收尾步骤），不用
 * {@link java.util.Random}：后者的算法虽然也是确定的，但要按顺序取数，不能直接取“第 n 个”。
 */
public final class GenRandom {

    private final long seed;

    public GenRandom(long seed) {
        this.seed = seed;
    }

    public long seed() {
        return seed;
    }

    /**
     * 一个 64 位的数。
     *
     * @param scope 用途，例如 enterprise.joinedAt；不同的用途互不相关
     * @param index 第几个对象
     * @param salt  同一个对象要取几个数时，用它区分
     */
    public long bits(String scope, long index, int salt) {
        long h = mix(seed ^ hash(scope));
        h = mix(h ^ (index * 0x9E3779B97F4A7C15L));
        return mix(h ^ (salt * 0xC2B2AE3D27D4EB4FL));
    }

    /** 0（含）到 bound（不含）之间的一个整数。 */
    public int below(String scope, long index, int salt, int bound) {
        if (bound <= 0) {
            throw new IllegalArgumentException("上界要大于 0");
        }
        return (int) Long.remainderUnsigned(bits(scope, index, salt), bound);
    }

    /** min（含）到 max（含）之间的一个整数。 */
    public int between(String scope, long index, int salt, int min, int max) {
        return min + below(scope, index, salt, max - min + 1);
    }

    private static long hash(String scope) {
        // FNV-1a：字符串变成数的办法也固定下来，不用 String.hashCode 只是为了 64 位
        long h = 0xCBF29CE484222325L;
        for (byte b : scope.getBytes(StandardCharsets.UTF_8)) {
            h = (h ^ (b & 0xFF)) * 0x100000001B3L;
        }
        return h;
    }

    private static long mix(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }
}
