package com.sdp.enterprise.qualification;

import com.sdp.enterprise.qualification.QualificationCategoryLookup.CategoryOption;
import java.util.List;

/**
 * 厂家申报时的可选项。
 *
 * @param categories 可以申报的大类，各自带着可以选的品名
 * @param items      材料清单里启用的项
 */
public record QualificationOptions(List<CategoryOption> categories, List<MaterialItem> items) {

    public QualificationOptions {
        categories = List.copyOf(categories);
        items = List.copyOf(items);
    }
}
