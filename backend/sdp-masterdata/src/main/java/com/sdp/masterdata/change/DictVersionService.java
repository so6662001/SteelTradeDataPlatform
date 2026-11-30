package com.sdp.masterdata.change;

import com.sdp.masterdata.change.persistence.biz.JdbcDictVersionStore;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * 字典版本号：读，以及在主数据变更生效时往上加。
 */
public class DictVersionService implements DictVersions {

    public static final int MAX_HISTORY = 200;

    private final JdbcDictVersionStore store;

    public DictVersionService(JdbcDictVersionStore store) {
        this.store = store;
    }

    @Override
    public DictVersion current(DictType type) {
        return store.find(type).orElseThrow(() -> new IllegalStateException("字典 " + type.code() + " 没有版本号"));
    }

    @Override
    public Map<DictType, DictVersion> all() {
        Map<DictType, DictVersion> versions = new EnumMap<>(DictType.class);
        store.all().forEach(version -> versions.put(version.type(), version));
        return versions;
    }

    @Override
    public List<DictVersion> history(DictType type, int limit) {
        if (limit < 1 || limit > MAX_HISTORY) {
            throw new IllegalArgumentException("一次取 1 到 " + MAX_HISTORY + " 条");
        }
        return store.history(type, limit);
    }

    /**
     * 这几种字典各出一个新版本。要在让字典内容变化的那个业务库事务里调用：内容和版本号一起提交、一起回滚。
     * 按固定的先后锁行，两张变更单同时生效不会互相等死。
     *
     * @param changeRef 哪张变更单带来的
     * @return 新的版本
     */
    public List<DictVersion> bump(Collection<DictType> types, String changeRef, LocalDateTime now) {
        return new TreeSet<>(types).stream().map(type -> {
            DictVersion current = store.lock(type)
                    .orElseThrow(() -> new IllegalStateException("字典 " + type.code() + " 没有版本号"));
            DictVersion next = new DictVersion(type, current.seq() + 1,
                    nextLabel(current.label(), now.toLocalDate()), changeRef, now);
            store.advance(current, next);
            return next;
        }).toList();
    }

    /** 版本号的写法：年.月.当月第几版。同一个月里接着往下数，换了月份从 01 起。 */
    static String nextLabel(String current, LocalDate today) {
        String month = String.format("%04d.%02d", today.getYear(), today.getMonthValue());
        int no = 1;
        if (current != null && current.startsWith(month + ".")) {
            String tail = current.substring(month.length() + 1);
            if (tail.matches("[0-9]{1,6}")) {
                no = Integer.parseInt(tail) + 1;
            }
        }
        return month + "." + String.format("%02d", no);
    }
}
