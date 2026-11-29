package com.sdp.audit;

import java.util.List;

/**
 * 把一批已经算好摘要的行追加进一张审计表。只有追加，没有别的操作。
 *
 * <p>一次调用要么整批写进去，要么一行都没有写进去（一个事务）；写不进去抛 {@link AuditStoreException}。
 * 一次最多 {@value #MAX_ROWS} 行。
 */
@FunctionalInterface
public interface AuditStore<T> {

    int MAX_ROWS = 1000;

    void append(List<Stamped<T>> rows);
}
