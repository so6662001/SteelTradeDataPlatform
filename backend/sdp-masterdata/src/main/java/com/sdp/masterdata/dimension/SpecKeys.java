package com.sdp.masterdata.dimension;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 规格写法的统一：各家把乘号写成 ×、x、X、＊，把直径符号写成 φ、Ф，大小写、空白也不一样；比较之前先统一。
 * 初始数据里的 match_key 是生成脚本 docs/dev/acceptance/T-M1-02/gen-seed.mjs 用同一个算法算的，改这里要改那边。
 */
public final class SpecKeys {

    private static final Pattern NUMBER = Pattern.compile("\\d+(?:\\.\\d+)?");
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private SpecKeys() {
    }

    /** 去掉前后的空白，乘号统一成 *，直径符号统一成 Φ。上报的写法先过这一步再拆。 */
    public static String text(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.strip().replaceAll("[×xX＊]", "*").replaceAll("[φФф]", "Φ");
    }

    /** 匹配用的写法：{@link #text} 以后去掉全部空白，字母大写。 */
    public static String key(String raw) {
        return text(raw).replaceAll("\\s+", "").toUpperCase(Locale.ROOT);
    }

    /** 写法里的数，按出现的先后。 */
    public static List<BigDecimal> numbers(String text) {
        List<BigDecimal> found = new ArrayList<>();
        if (text == null) {
            return found;
        }
        Matcher matcher = NUMBER.matcher(text);
        while (matcher.find()) {
            // 位数多得离谱的不是规格里的数，不认
            if (matcher.group().length() <= 12) {
                found.add(new BigDecimal(matcher.group()));
            }
        }
        return found;
    }

    /** 写法里的第一个数；没有时为 null。 */
    public static BigDecimal firstNumber(String text) {
        List<BigDecimal> found = numbers(text);
        return found.isEmpty() ? null : found.get(0);
    }

    /** 去掉末尾的 0 的写法：2.0 是 2，2.750 是 2.75。 */
    public static String plain(BigDecimal value) {
        return value.signum() == 0 ? "0" : value.stripTrailingZeros().toPlainString();
    }

    /** 数值取值显示的写法（照原型）：100 以上的原样，以下的两位小数再去掉末尾的一个 0，所以 2 显示成 2.0。 */
    public static String display(BigDecimal value) {
        if (value.compareTo(HUNDRED) >= 0) {
            return plain(value);
        }
        String fixed = value.setScale(2, RoundingMode.HALF_UP).toPlainString();
        return fixed.endsWith("0") ? fixed.substring(0, fixed.length() - 1) : fixed;
    }

    /** 对照表里外径的匹配写法。 */
    public static String odKey(BigDecimal outerDiameter) {
        return "OD:" + plain(outerDiameter);
    }

    /** 对照表里英制、俗称的匹配写法：英寸、吋都算寸，几种引号都算 "。 */
    public static String inchKey(String name) {
        return "IN:" + inchText(name);
    }

    static String inchText(String name) {
        return key(name).replaceAll("英寸|吋", "寸").replaceAll("[″”]", "\"");
    }
}
