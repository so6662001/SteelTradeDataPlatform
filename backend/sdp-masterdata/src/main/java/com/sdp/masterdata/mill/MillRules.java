package com.sdp.masterdata.mill;

import com.sdp.common.error.BizException;
import com.sdp.masterdata.material.MatchText;
import com.sdp.masterdata.material.MaterialErrorCode;
import com.sdp.masterdata.material.MaterialRules;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 生产厂家与品牌的规则，都是不碰数据库的纯函数：不合规则就抛出带错误码的异常。校验和生效用的是同一套。
 * 名称、别名的写法规则和材质牌号的是同一套（{@link MaterialRules}）。
 *
 * <p>规则和出处（没有写出处的是〔自行决定〕，在 backend/README.md“材质、生产厂家与品牌”里逐条列了）：
 * <ul>
 *   <li>生产厂家和品牌名称不能为空（原型的校验）；</li>
 *   <li>品牌至少一个适用的大类（原型的校验），最多 {@value #MAX_CATEGORIES} 个，不能重复；</li>
 *   <li>“无品牌”是标准值，全平台只有一个：别的品牌的名称、别名归一以后都不能是“无品牌”；
 *       它不能停用、不能关联企业、不写“没有关联的说明”，只能维护别名和适用的大类（MD-31 第 5 点、原型的编辑表单）；</li>
 *   <li>关联企业必须填写归属依据（商标注册号或授权文件），不超过 {@value #MAX_BASIS_LENGTH} 个字（原型的校验）；</li>
 *   <li>已经关联的品牌不写“没有关联的说明”；说明不超过 {@value #MAX_NOTE_LENGTH} 个字。</li>
 * </ul>
 */
public final class MillRules {

    public static final int MAX_CATEGORIES = 30;
    public static final int MAX_BASIS_LENGTH = 200;
    public static final int MAX_NOTE_LENGTH = 100;

    private static final Pattern CATEGORY_CODE = Pattern.compile("[A-Z][A-Z0-9_]{0,31}");
    private static final String NO_BRAND_NORM = MatchText.normalize(Brand.NO_BRAND_NAME);

    private MillRules() {
    }

    /** 生产厂家的标准名：整理以后返回。 */
    public static String millName(String name) {
        return MaterialRules.word("生产厂家名称", name);
    }

    /** 所属集团：整理以后返回，空的返回 null。 */
    public static String groupName(String groupName) {
        return MaterialRules.optionalText("所属集团", groupName, MaterialRules.MAX_WORD_LENGTH);
    }

    /** 新品牌的名称：整理以后返回。不能叫“无品牌”。 */
    public static String brandName(String name) {
        String cleaned = MaterialRules.word("品牌名称", name);
        if (MatchText.normalize(cleaned).equals(NO_BRAND_NORM)) {
            throw new BizException(MaterialErrorCode.NO_BRAND_PROTECTED,
                    MaterialErrorCode.NO_BRAND_PROTECTED.message() + "：“无品牌”已经有了，不能再建一个");
        }
        return cleaned;
    }

    /**
     * 品牌的别名：整理以后返回。普通品牌的别名不能是“无品牌”（免得没有品牌的货被归到一个真的品牌上）。
     *
     * @param brandName     品牌名称，已经整理过
     * @param standardValue 是不是标准值“无品牌”自己
     */
    public static List<String> brandAliases(String brandName, boolean standardValue, List<String> aliases) {
        List<String> cleaned = MaterialRules.aliases(brandName, aliases);
        if (!standardValue && cleaned.stream().anyMatch(a -> MatchText.normalize(a).equals(NO_BRAND_NORM))) {
            throw new BizException(MaterialErrorCode.NO_BRAND_PROTECTED,
                    MaterialErrorCode.NO_BRAND_PROTECTED.message() + "：“无品牌”不能当别的品牌的别名");
        }
        return cleaned;
    }

    /** 品牌适用的大类：至少一个，不重复，写法是大类编码的样子。存在不存在由调用方去品类树核对。 */
    public static List<String> categoryCodes(List<String> categoryCodes) {
        if (categoryCodes.isEmpty()) {
            throw invalid("品牌至少要有一个适用的大类");
        }
        if (categoryCodes.size() > MAX_CATEGORIES) {
            throw invalid("适用的大类不能超过 " + MAX_CATEGORIES + " 个");
        }
        Set<String> seen = new LinkedHashSet<>();
        for (String code : categoryCodes) {
            if (code == null || !CATEGORY_CODE.matcher(code).matches()) {
                throw invalid("大类编码的写法不对");
            }
            if (!seen.add(code)) {
                throw invalid("适用的大类“" + code + "”重复了");
            }
        }
        return new ArrayList<>(seen);
    }

    /** 归属依据：必填，整理以后返回。 */
    public static String ownerBasis(String basis) {
        String cleaned = MaterialRules.optionalText("归属依据", basis, MAX_BASIS_LENGTH);
        if (cleaned == null) {
            throw invalid("关联企业要填写归属依据（商标注册号或授权文件）");
        }
        return cleaned;
    }

    /** 没有关联的说明：整理以后返回，空的返回 null。 */
    public static String linkNote(String note) {
        return MaterialRules.optionalText("没有关联的说明", note, MAX_NOTE_LENGTH);
    }

    /** 企业标识要是正数。 */
    public static long enterpriseId(long enterpriseId) {
        if (enterpriseId <= 0) {
            throw invalid("企业标识不对");
        }
        return enterpriseId;
    }

    /**
     * 是不是本厂品牌（MD-31）。四个条件都满足才是，见 {@link BrandDictionary}。
     *
     * @param brand               品牌
     * @param brandCategories     品牌适用的大类
     * @param enterpriseIds       购买主体的成员企业
     * @param qualifiedCategories 这些企业现在有效的资格大类
     * @param categoryCode        问的是哪个大类
     */
    public static boolean ownBrand(Brand brand, Set<String> brandCategories, Set<Long> enterpriseIds,
            Set<String> qualifiedCategories, String categoryCode) {
        return categoryCode != null && brand.enabled() && !brand.standardValue() && brand.linked()
                && enterpriseIds.contains(brand.ownerEnterpriseId()) && brandCategories.contains(categoryCode)
                && qualifiedCategories.contains(categoryCode);
    }

    static BizException invalid(String detail) {
        return new BizException(MaterialErrorCode.CHANGE_INVALID,
                MaterialErrorCode.CHANGE_INVALID.message() + "：" + detail);
    }
}
