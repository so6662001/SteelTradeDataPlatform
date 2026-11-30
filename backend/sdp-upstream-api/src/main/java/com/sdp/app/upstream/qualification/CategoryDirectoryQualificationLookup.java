package com.sdp.app.upstream.qualification;

import com.sdp.enterprise.qualification.QualificationCategoryLookup;
import com.sdp.masterdata.category.CategoryDirectory;
import com.sdp.masterdata.category.CategoryDirectory.CategoryNode;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.ObjectProvider;

/**
 * 资格品类和自产品名问品类树（主数据的 {@link CategoryDirectory}）：大类存不存在、启用没有、在不在受理范围内、是不是钢材、
 * 下面有哪些品名，都以品类树为准，每次都现查。归口项（“其他”）不是一个具体的品名，不能当自产品名申报，这里不带。
 *
 * <p>企业模块和主数据模块互相不依赖，所以这个适配器放在应用里；业务后台和上游查询服务各有一份，内容一样。
 */
final class CategoryDirectoryQualificationLookup implements QualificationCategoryLookup {

    private final ObjectProvider<CategoryDirectory> directory;

    CategoryDirectoryQualificationLookup(ObjectProvider<CategoryDirectory> directory) {
        this.directory = directory;
    }

    @Override
    public List<CategoryOption> declarable() {
        return directory.getObject().tree().categories().stream()
                .filter(node -> node.category().enabled())
                .map(node -> of(node, true)).toList();
    }

    @Override
    public Map<String, CategoryOption> lookup(Collection<String> categoryCodes) {
        Map<String, CategoryOption> found = new LinkedHashMap<>();
        if (categoryCodes == null || categoryCodes.isEmpty()) {
            return found;
        }
        Set<String> wanted = Set.copyOf(categoryCodes);
        for (CategoryNode node : directory.getObject().tree().categories()) {
            if (wanted.contains(node.category().code())) {
                found.put(node.category().code(), of(node, false));
            }
        }
        return found;
    }

    private static CategoryOption of(CategoryNode node, boolean enabledOnly) {
        List<ProductOption> products = node.products().stream().map(CategoryDirectory.ProductNode::product)
                .filter(product -> !product.longTail() && (!enabledOnly || product.enabled()))
                .map(product -> new ProductOption(product.productId(), product.name(), product.enabled())).toList();
        return new CategoryOption(node.category().code(), node.category().name(), node.category().enabled(),
                node.category().accepted(), node.category().steel(), products);
    }
}
