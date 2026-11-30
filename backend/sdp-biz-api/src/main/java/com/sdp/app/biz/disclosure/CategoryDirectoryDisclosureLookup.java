package com.sdp.app.biz.disclosure;

import com.sdp.masterdata.category.CategoryDirectory;
import com.sdp.masterdata.category.CategoryDirectory.CategoryNode;
import com.sdp.params.disclosure.DisclosureCategory;
import com.sdp.params.disclosure.DisclosureCategoryLookup;
import java.util.List;
import java.util.Optional;
import org.springframework.beans.factory.ObjectProvider;

/**
 * 披露粒度问品类树（主数据的 {@link CategoryDirectory}）：有哪些大类、启用没有、当前的标准化深度到哪一级，
 * 都以品类树为准，每次都现查（整棵树一次读出来，几张小表各读一遍）。
 *
 * <p>参数中心和主数据模块互相不依赖，所以这个适配器放在应用里。
 */
final class CategoryDirectoryDisclosureLookup implements DisclosureCategoryLookup {

    private final ObjectProvider<CategoryDirectory> directory;

    CategoryDirectoryDisclosureLookup(ObjectProvider<CategoryDirectory> directory) {
        this.directory = directory;
    }

    @Override
    public Optional<DisclosureCategory> find(String categoryCode) {
        return all().stream().filter(category -> category.code().equals(categoryCode)).findFirst();
    }

    @Override
    public List<DisclosureCategory> all() {
        return directory.getObject().tree().categories().stream().map(CategoryDirectoryDisclosureLookup::of).toList();
    }

    private static DisclosureCategory of(CategoryNode node) {
        return new DisclosureCategory(node.category().code(), node.category().name(), node.category().enabled(),
                node.depth().orElse(null));
    }
}
