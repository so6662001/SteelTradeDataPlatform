package com.sdp.datagen.core;

/**
 * 把 n 个对象分到几类里，每类的个数事先定好、一个不差，而且哪个对象落在哪一类看上去是打散的。
 * 比如 200 家下游企业正好 140 家小型、50 家中型、10 家大型，但不是“前 140 家都是小型”。
 *
 * <p>做法：先用一个由种子定的一一对应把序号打乱（乘一个和 n 互质的数再加一个数，对 n 取余），
 * 打乱以后的位置落在第几段就是第几类。直接算，不用把 n 个对象都排一遍，所以随便取哪一个的类别都很快。
 */
public final class Allocation {

    private final int size;
    private final long multiplier;
    private final long offset;
    private final long[] upperBounds;

    private Allocation(int size, long multiplier, long offset, long[] upperBounds) {
        this.size = size;
        this.multiplier = multiplier;
        this.offset = offset;
        this.upperBounds = upperBounds;
    }

    /**
     * @param counts 每一类的个数，加起来就是对象的总数
     * @param key    决定怎么打乱的数，一般取自 {@link GenRandom#bits}
     */
    public static Allocation of(long[] counts, long key) {
        long total = 0;
        long[] upperBounds = new long[counts.length];
        for (int i = 0; i < counts.length; i++) {
            if (counts[i] < 0) {
                throw new IllegalArgumentException("个数不能是负数");
            }
            total += counts[i];
            upperBounds[i] = total;
        }
        if (total > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("对象太多了：" + total);
        }
        int size = (int) total;
        if (size == 0) {
            return new Allocation(0, 1, 0, upperBounds);
        }
        long multiplier = 1 + Long.remainderUnsigned(key, size);
        while (gcd(multiplier, size) != 1) {
            multiplier++;
        }
        long offset = Long.remainderUnsigned(key >>> 20, size);
        return new Allocation(size, multiplier % size, offset, upperBounds);
    }

    /** 对象的总数。 */
    public int size() {
        return size;
    }

    /** 第 index 个对象（从 0 起）落在第几类（从 0 起）。 */
    public int classOf(int index) {
        if (index < 0 || index >= size) {
            throw new IndexOutOfBoundsException("序号要在 0 到 " + (size - 1) + " 之间：" + index);
        }
        long position = (multiplier * index + offset) % size;
        for (int i = 0; i < upperBounds.length; i++) {
            if (position < upperBounds[i]) {
                return i;
            }
        }
        throw new IllegalStateException("不会到这里");
    }

    private static long gcd(long a, long b) {
        while (b != 0) {
            long t = a % b;
            a = b;
            b = t;
        }
        return a;
    }
}
