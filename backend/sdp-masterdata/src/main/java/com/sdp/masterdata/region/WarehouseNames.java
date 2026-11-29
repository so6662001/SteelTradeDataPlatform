package com.sdp.masterdata.region;

import java.text.Normalizer;
import java.util.Locale;

/**
 * 仓库名称、别名、地址的归一，只用来比较，不改变显示的原样〔自行决定〕。
 *
 * <p>企业上传的仓库名五花八门：全角半角混用、中间带空格、字母大小写不一。归一以后再比，
 * “望亭 1 号库”“望亭１号库”“望亭1号库”是同一个词。
 */
public final class WarehouseNames {

    private WarehouseNames() {
    }

    /**
     * 名称和别名的归一：全角转半角（兼容等价的字符统一成一种写法）、去掉所有空白、字母转小写。
     * 标点不动：名称里的括号、横线可能正是两个仓库的区别。null 当空串。
     */
    public static String normalize(String text) {
        if (text == null) {
            return "";
        }
        String folded = Normalizer.normalize(text, Normalizer.Form.NFKC);
        StringBuilder out = new StringBuilder(folded.length());
        folded.codePoints().filter(c -> !Character.isWhitespace(c) && !Character.isSpaceChar(c))
                .forEach(out::appendCodePoint);
        return out.toString().toLowerCase(Locale.ROOT);
    }

    /**
     * 地址的归一：在名称归一的基础上再去掉标点，只留字母、数字和汉字。地址只用来判断疑似重复，不用来匹配。
     */
    public static String normalizeAddress(String address) {
        String folded = normalize(address);
        StringBuilder out = new StringBuilder(folded.length());
        folded.codePoints().filter(Character::isLetterOrDigit).forEach(out::appendCodePoint);
        return out.toString();
    }

    /** 给人看的文字入库前的整理：去掉首尾空白。null 当空串。 */
    public static String clean(String text) {
        return text == null ? "" : text.strip();
    }
}
