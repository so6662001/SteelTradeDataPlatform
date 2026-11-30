package com.sdp.masterdata.material;

import java.text.Normalizer;
import java.util.Locale;

/**
 * 材质牌号、品牌的写法怎么归一〔自行决定〕。归一只用来比较和查找，不改变显示的原样。
 *
 * <p>企业上传的写法五花八门：全角半角混用、中间带空格、字母大小写不一。归一以后再比，
 * “HRB400E”“hrb400e”“ＨＲＢ４００Ｅ”“HRB 400E”是同一个词。和仓库名称的归一是同一个办法。
 */
public final class MatchText {

    private MatchText() {
    }

    /**
     * 全角转半角（兼容等价的字符统一成一种写法）、去掉所有空白、字母转小写。
     * 标点不动：牌号里的加号、井号、横线正是牌号之间的区别（DX51D+Z、20#）。null 当空串。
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

    /** 给人看的文字入库前的整理：去掉首尾空白，中间连续的空白收成一个空格。null 当空串。 */
    public static String clean(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(text.length());
        boolean pendingSpace = false;
        for (int i = 0; i < text.length(); ) {
            int c = text.codePointAt(i);
            i += Character.charCount(c);
            if (Character.isWhitespace(c) || Character.isSpaceChar(c)) {
                pendingSpace = out.length() > 0;
                continue;
            }
            if (pendingSpace) {
                out.append(' ');
                pendingSpace = false;
            }
            out.appendCodePoint(c);
        }
        return out.toString();
    }
}
