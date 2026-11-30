package com.sdp.enterprise.admission;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 按一份放在内存里的清单回答。品类主数据接进来以前的默认实现，也给测试用。
 *
 * <p>{@link #prototypeCatalog()} 的清单抄自原型，不是业务方确认的受理范围（品类受理范围见需求的待确认 N-10、N-48）：
 * <ul>
 *   <li>八个钢材大类和非钢材的“配套辅材”：docs/prototype/assets/js/mock.js 的 CAT_ABBR、NS_CAT_NAME，都在受理范围内；</li>
 *   <li>水泥、五金工具、电线电缆、砂石、焊材：docs/prototype/admin/ns-downstream.html 准入审核页签里
 *       “不在受理范围内”的示例大类。</li>
 * </ul>
 * 编码是这里自己起的；品类模块的大类编码定了以后以它为准，这份清单只在没有接品类模块时用。
 */
public final class InMemoryAcceptedCategoryLookup implements AcceptedCategoryLookup {

    private final Map<String, CategoryAcceptance> byCode = new LinkedHashMap<>();

    public InMemoryAcceptedCategoryLookup(List<CategoryAcceptance> catalog) {
        for (CategoryAcceptance category : catalog) {
            if (!category.exists()) {
                throw new IllegalArgumentException("清单里的大类都应当是存在的：" + category.categoryCode());
            }
            if (byCode.put(category.categoryCode(), category) != null) {
                throw new IllegalArgumentException("大类编码重复：" + category.categoryCode());
            }
        }
    }

    /** 抄自原型的清单，出处见类的说明。 */
    public static InMemoryAcceptedCategoryLookup prototypeCatalog() {
        return new InMemoryAcceptedCategoryLookup(List.of(
                accepted("STEEL_CONSTRUCTION", "建筑钢材", true),
                accepted("STEEL_HOT_ROLLED", "热轧板卷", true),
                accepted("STEEL_PLATE", "中厚板", true),
                accepted("STEEL_COLD_COATED", "冷轧及涂镀", true),
                accepted("STEEL_PIPE", "管材", true),
                accepted("STEEL_SECTION", "型钢", true),
                accepted("STEEL_SPECIAL", "优特钢", true),
                accepted("STEEL_STAINLESS", "不锈钢", true),
                accepted("NS_ACCESSORY", "配套辅材", false),
                notAccepted("NS_CEMENT", "水泥"),
                notAccepted("NS_HARDWARE", "五金工具"),
                notAccepted("NS_CABLE", "电线电缆"),
                notAccepted("NS_AGGREGATE", "砂石"),
                notAccepted("NS_WELDING", "焊材")));
    }

    private static CategoryAcceptance accepted(String code, String name, boolean steel) {
        return new CategoryAcceptance(code, name, true, true, true, steel);
    }

    private static CategoryAcceptance notAccepted(String code, String name) {
        return new CategoryAcceptance(code, name, true, true, false, false);
    }

    @Override
    public Map<String, CategoryAcceptance> lookup(Collection<String> categoryCodes) {
        Map<String, CategoryAcceptance> found = new LinkedHashMap<>();
        for (String code : categoryCodes) {
            CategoryAcceptance category = byCode.get(code);
            found.put(code, category == null ? CategoryAcceptance.unknown(code) : category);
        }
        return found;
    }

    @Override
    public List<CategoryAcceptance> declarable() {
        List<CategoryAcceptance> options = new ArrayList<>();
        for (CategoryAcceptance category : byCode.values()) {
            if (category.declarable()) {
                options.add(category);
            }
        }
        return options;
    }
}
