package com.sdp.common.paging;

import java.util.List;

/**
 * 键集分页的一页结果。
 *
 * @param items      这一页的数据
 * @param nextCursor 取下一页用的游标；没有下一页时是 null。游标对调用方是不透明的字符串
 */
public record KeysetPage<T>(List<T> items, String nextCursor) {

    public KeysetPage {
        items = List.copyOf(items);
    }

    public boolean hasMore() {
        return nextCursor != null;
    }
}
