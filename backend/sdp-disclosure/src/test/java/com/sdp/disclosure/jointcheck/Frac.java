package com.sdp.disclosure.jointcheck;

/**
 * 精确的有理数，行化简用。分子分母是 long，溢出时抛 {@link ArithmeticException}，不悄悄算错；
 * 调用方把溢出当成“这一块算不了”，按不通过处理。
 */
record Frac(long num, long den) {

    static final Frac ZERO = new Frac(0, 1);
    static final Frac ONE = new Frac(1, 1);

    static Frac of(long num, long den) {
        if (den == 0) {
            throw new ArithmeticException("分母为零");
        }
        if (num == 0) {
            return ZERO;
        }
        long g = gcd(Math.abs(num), Math.abs(den));
        long n = num / g;
        long d = den / g;
        if (d < 0) {
            n = Math.negateExact(n);
            d = Math.negateExact(d);
        }
        return n == 1 && d == 1 ? ONE : new Frac(n, d);
    }

    boolean isZero() {
        return num == 0;
    }

    boolean isOne() {
        return num == 1 && den == 1;
    }

    Frac plus(Frac other) {
        if (other.num == 0) {
            return this;
        }
        if (num == 0) {
            return other;
        }
        if (den == 1 && other.den == 1) {
            return of(Math.addExact(num, other.num), 1);
        }
        return of(Math.addExact(Math.multiplyExact(num, other.den), Math.multiplyExact(other.num, den)),
                Math.multiplyExact(den, other.den));
    }

    Frac minus(Frac other) {
        return other.num == 0 ? this : plus(new Frac(Math.negateExact(other.num), other.den));
    }

    Frac times(Frac other) {
        if (num == 0 || other.num == 0) {
            return ZERO;
        }
        if (other.isOne()) {
            return this;
        }
        if (isOne()) {
            return other;
        }
        return of(Math.multiplyExact(num, other.num), Math.multiplyExact(den, other.den));
    }

    Frac dividedBy(Frac other) {
        if (other.num == 0) {
            throw new ArithmeticException("除以零");
        }
        return of(Math.multiplyExact(num, other.den), Math.multiplyExact(den, other.num));
    }

    private static long gcd(long a, long b) {
        long x = a;
        long y = b;
        while (y != 0) {
            long t = x % y;
            x = y;
            y = t;
        }
        return x;
    }
}
