package com.sdp.masterdata.dict;

import com.sdp.common.error.BizException;
import java.util.regex.Pattern;

/**
 * 给 ERP 看的字典版本号怎么写。
 *
 * <p>九种字典里有六种直接用 {@code md_dict_version} 的标签（年.月.当月第几版）：它们的内容只通过主数据变更流程改，
 * 生效的那个事务里标签一定跟着涨。另外三种的内容还会因为别的事变，标签不跟着涨，所以在标签后面拼一段：
 * <ul>
 *   <li>地区：行政区划靠同步批次改，不走变更单（OQ-196）。拼上最近一批的序号，{@code 2026.11.01-r3}。
 *       批次和内容是同一个事务写的，所以一定对得上；</li>
 *   <li>枚举：内容写在代码里，发版才变。拼上内容的指纹，{@code 2026.11.01-e1a2b3c4}；</li>
 *   <li>统计维度模板：条目是按品名给的，新增品名只涨品类字典的版本号，不涨这一种的。拼上品类字典的版本序号，
 *       {@code 2026.11.01-c5}。品类字典一变它就跟着变，ERP 会多拉几次，但不会漏。</li>
 * </ul>
 * ERP 只拿版本号比相同不相同，不比大小，所以后面拼什么不影响它。
 */
public final class DictVersionRule {

    /** 版本号最长多少个字符。标签最长 16，后面拼的一段不会超过 20。 */
    public static final int MAX_LENGTH = 40;

    private static final Pattern WELL_FORMED = Pattern.compile("[0-9A-Za-z][0-9A-Za-z._-]*");

    private DictVersionRule() {
    }

    public static String region(String label, long syncSeq) {
        return label + "-r" + syncSeq;
    }

    public static String enums(String label, String fingerprint) {
        return label + "-e" + fingerprint;
    }

    public static String templates(String label, long categorySeq) {
        return label + "-c" + categorySeq;
    }

    /**
     * 调用方传来的版本号（sinceVersion、bandDictVersion）看上去是不是一个版本号。只看写法，不看有没有过这一版：
     * 没有过的版本号就是“和现行的不一样”。
     */
    public static String requireWellFormed(String version) {
        if (version == null || version.isEmpty() || version.length() > MAX_LENGTH
                || !WELL_FORMED.matcher(version).matches()) {
            throw new BizException(DictErrorCode.DICT_VERSION_INVALID);
        }
        return version;
    }
}
