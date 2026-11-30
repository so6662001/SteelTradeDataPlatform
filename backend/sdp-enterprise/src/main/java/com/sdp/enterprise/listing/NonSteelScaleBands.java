package com.sdp.enterprise.listing;

import com.sdp.common.error.BizException;
import com.sdp.common.params.ParamErrorCode;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * 规模档（非钢材）的一组分界值（万元）：n 个分界值把年销售额分成 n+1 档。
 * 默认是 500、2000、10000（四档，PRD 08 第 7.7 节的示例值，待业务确认 N-83）。
 *
 * @param boundaries 分界值，从小到大，各不相同，都是正整数；1 到 {@link #MAX_BOUNDARIES} 个
 */
public record NonSteelScaleBands(List<Integer> boundaries) {

    public static final int MAX_BOUNDARIES = 9;

    /** 一个分界值最大到多少万元（一千亿元）。 */
    public static final int MAX_BOUNDARY_WAN = 10_000_000;

    public static final NonSteelScaleBands DEFAULT = new NonSteelScaleBands(List.of(500, 2000, 10_000));

    public NonSteelScaleBands {
        if (boundaries == null || boundaries.isEmpty() || boundaries.size() > MAX_BOUNDARIES) {
            throw new IllegalArgumentException("分界值要有 1 到 " + MAX_BOUNDARIES + " 个");
        }
        int previous = 0;
        for (Integer boundary : boundaries) {
            if (boundary == null || boundary <= previous || boundary > MAX_BOUNDARY_WAN) {
                throw new IllegalArgumentException("分界值要是从小到大、各不相同的正整数（万元），最大 " + MAX_BOUNDARY_WAN);
            }
            previous = boundary;
        }
        boundaries = List.copyOf(boundaries);
    }

    /**
     * 解析提交上来的内容：一组整数，写成 JSON 数组（[500,2000,10000]）或者逗号分开都行。
     *
     * @throws BizException 内容不合要求（参数中心的 VALUE_INVALID），说明给提交的人看
     */
    public static NonSteelScaleBands parse(String raw) {
        if (raw == null) {
            throw invalid("分界值不能为空");
        }
        String text = raw.strip();
        if (text.startsWith("[") && text.endsWith("]")) {
            text = text.substring(1, text.length() - 1);
        }
        List<Integer> values = new ArrayList<>();
        for (String part : text.split("[,，]", -1)) {
            String item = part.strip();
            if (!item.matches("[0-9]{1,8}")) {
                throw invalid("分界值要是整数（万元），用逗号分开");
            }
            values.add(Integer.parseInt(item));
        }
        try {
            return new NonSteelScaleBands(values);
        } catch (IllegalArgumentException e) {
            throw invalid(e.getMessage());
        }
    }

    /** 存进库里的写法：JSON 数组，没有空格。 */
    public String canonical() {
        return boundaries.stream().map(String::valueOf).collect(Collectors.joining(",", "[", "]"));
    }

    /** 表里那一列的写法：逗号分开。 */
    public String joined() {
        return boundaries.stream().map(String::valueOf).collect(Collectors.joining(","));
    }

    /** 给人看的写法。 */
    public String describe() {
        return "分界值（万元）：" + boundaries.stream().map(String::valueOf).collect(Collectors.joining("、"));
    }

    /** 各档，从低到高。 */
    public List<NonSteelBand> bands() {
        List<NonSteelBand> bands = new ArrayList<>();
        int lower = 0;
        for (int boundary : boundaries) {
            bands.add(new NonSteelBand(lower, boundary));
            lower = boundary;
        }
        bands.add(new NonSteelBand(lower, null));
        return bands;
    }

    /** declared 是不是现行的一档（上下界一模一样）。 */
    public boolean contains(NonSteelBand declared) {
        return bands().contains(declared);
    }

    /**
     * 以前申报的一档在现行分界值下归到哪一档：整个落在现行某一档里的归到那一档；
     * 跨了现行的分界值、落不进任何一档的返回空，企业须重新选择。
     */
    public Optional<NonSteelBand> resolve(NonSteelBand declared) {
        return bands().stream().filter(declared::within).findFirst();
    }

    private static BizException invalid(String message) {
        return new BizException(ParamErrorCode.VALUE_INVALID, message);
    }
}
