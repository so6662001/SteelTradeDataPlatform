package com.sdp.masterdata.mill;

import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 按内存里的一份清单回答“这家企业有哪些资格大类”。两个用处：
 * 厂家资格（T-M1-08）接进来以前的默认实现（清单是空的，谁都没有资格）；测试里的替身（用 {@link #put} 放进清单）。
 */
public class InMemoryQualifiedCategoryLookup implements QualifiedCategoryLookup {

    private final Map<Long, Set<String>> qualified = new ConcurrentHashMap<>();

    /** 登记一家企业的资格大类，覆盖原来的；给一个空的就是没有资格。 */
    public InMemoryQualifiedCategoryLookup put(long enterpriseId, Collection<String> categoryCodes) {
        if (categoryCodes.isEmpty()) {
            qualified.remove(enterpriseId);
        } else {
            qualified.put(enterpriseId, Set.copyOf(categoryCodes));
        }
        return this;
    }

    public void clear() {
        qualified.clear();
    }

    @Override
    public Set<String> qualifiedCategoryCodes(long enterpriseId) {
        return qualified.getOrDefault(enterpriseId, Set.of());
    }
}
