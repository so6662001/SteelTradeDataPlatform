package com.sdp.app.downstream.admission;

import com.sdp.enterprise.admission.AcceptedCategoryLookup;
import com.sdp.enterprise.admission.CategoryAcceptance;
import com.sdp.masterdata.category.CategoryDirectory;
import com.sdp.masterdata.category.CategoryDirectory.CategoryFacts;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.ObjectProvider;

/**
 * 准入的受理范围问品类树（主数据的 {@link CategoryDirectory}）：大类存不存在、启用没有、在不在受理范围内、是不是钢材，
 * 都以品类树为准，每次都现查。
 *
 * <p>企业模块和主数据模块互相不依赖，所以这个适配器放在应用里；业务后台和下游查询服务各有一份，内容一样。
 */
final class CategoryDirectoryAcceptedLookup implements AcceptedCategoryLookup {

    private final ObjectProvider<CategoryDirectory> directory;

    CategoryDirectoryAcceptedLookup(ObjectProvider<CategoryDirectory> directory) {
        this.directory = directory;
    }

    @Override
    public Map<String, CategoryAcceptance> lookup(Collection<String> categoryCodes) {
        Map<String, CategoryAcceptance> found = new LinkedHashMap<>();
        if (categoryCodes == null || categoryCodes.isEmpty()) {
            return found;
        }
        Map<String, CategoryFacts> facts = directory.getObject().lookup(categoryCodes);
        for (String code : categoryCodes) {
            CategoryFacts category = facts.get(code);
            found.put(code, category == null ? CategoryAcceptance.unknown(code) : of(category));
        }
        return found;
    }

    @Override
    public List<CategoryAcceptance> declarable() {
        return directory.getObject().categories().stream().map(CategoryDirectoryAcceptedLookup::of)
                .filter(CategoryAcceptance::declarable).toList();
    }

    private static CategoryAcceptance of(CategoryFacts category) {
        return new CategoryAcceptance(category.code(), category.name(), true, category.enabled(), category.usable(),
                category.steel());
    }
}
