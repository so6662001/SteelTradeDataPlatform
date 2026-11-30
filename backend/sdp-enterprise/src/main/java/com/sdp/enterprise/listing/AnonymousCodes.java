package com.sdp.enterprise.listing;

import java.util.Map;
import java.util.random.RandomGenerator;

/**
 * 匿名编号的写法（PV-73）：“大区·大类简称·序号”，例如“华东·建材·K4821”。
 *
 * <p>序号是随机分配的一个大写字母加四位数字，不含注册地、规模、入驻顺序，所以不能拿来和入驻时间、邀请时间对照。
 * 开头的大区和大类简称是展示时拼的，随画像变化；序号定了以后不变。
 */
public final class AnonymousCodes {

    /** 序号开头用的字母：去掉了容易和数字看混的 I、O。 */
    static final String LETTERS = "ABCDEFGHJKLMNPQRSTUVWXYZ";

    /** 给企业自己看时，序号的位置显示成这个：每家厂家看到的序号不一样，企业这里一个都不给。 */
    static final String MASK = "*****";

    private static final String SEPARATOR = "·";

    /** 大类编码 → 编号里用的简称。照原型 mock.js 的 CAT_ABBR。 */
    private static final Map<String, String> ABBREVIATIONS = Map.of(
            "CONSTRUCTION_STEEL", "建材", "HOT_ROLLED_COIL", "热卷", "MEDIUM_PLATE", "中板",
            "COLD_ROLLED_COATED", "冷镀", "PIPE", "管材", "SECTION_STEEL", "型钢", "SPECIAL_STEEL", "优特",
            "STAINLESS_STEEL", "不锈", "AUX_MATERIAL", "辅材");

    private AnonymousCodes() {
    }

    /** 随机取一个序号。 */
    public static String randomSuffix(RandomGenerator random) {
        return LETTERS.charAt(random.nextInt(LETTERS.length())) + String.format("%04d", random.nextInt(10_000));
    }

    public static boolean validSuffix(String suffix) {
        return suffix != null && suffix.length() == 5 && LETTERS.indexOf(suffix.charAt(0)) >= 0
                && suffix.substring(1).chars().allMatch(Character::isDigit);
    }

    /**
     * 大类在编号里的简称：有对照的用对照，没有的取名称的前两个字。
     *
     * @param categoryName 大类名称；不知道时传编码
     */
    public static String abbreviation(String categoryCode, String categoryName) {
        String known = ABBREVIATIONS.get(categoryCode);
        if (known != null) {
            return known;
        }
        String name = categoryName == null || categoryName.isBlank() ? categoryCode : categoryName;
        return name.length() <= 2 ? name : name.substring(0, 2);
    }

    /** 完整的编号。 */
    public static String display(String area, String categoryAbbreviation, String suffix) {
        return area + SEPARATOR + categoryAbbreviation + SEPARATOR + suffix;
    }

    /** 给企业自己看的样子：序号打码。 */
    public static String masked(String area, String categoryAbbreviation) {
        return display(area, categoryAbbreviation, MASK);
    }
}
