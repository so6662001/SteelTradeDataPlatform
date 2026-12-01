package com.sdp.masterdata.dict;

import com.sdp.masterdata.change.DictType;
import java.util.List;

/**
 * 一种字典某一版的全部内容。
 *
 * @param version 给 ERP 看的版本号，见 {@link DictVersionRule}
 * @param items   条目，类型见 {@link DictItems}；不可变
 */
public record DictContent(DictType type, String version, List<?> items) {

    public DictContent {
        items = List.copyOf(items);
    }
}
