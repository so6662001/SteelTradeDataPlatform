package com.sdp.masterdata.region;

import com.sdp.common.error.BizException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 拿一份行政区划清单和字典比对，算出要做的变化。纯计算，不碰数据库。
 *
 * <p>规则〔自行决定〕（依据：需求 10.2 采用国家行政区划代码；PG-O08“同步行政区划”“区划变更记录”）：
 * <ul>
 *   <li>代码是不变的。字典里没有的代码是新增；字典里有的，名称、上级以清单为准（更名、改了上级）；
 *       字典里已经停用而清单里又出现的，重新启用。一个代码的层级不许变，变了说明清单有问题；</li>
 *   <li>代码只停用、不删除。停用有两种来路：清单的 retired 里明确列出（可以带上并入了哪个代码）；
 *       或者清单声明是完整的（full），而且某个上级出现在清单里，字典里它下面启用的、清单里却没有的下级。
 *       省级代码只能明确停用：一份只有一个省的清单不会把别的省停掉；</li>
 *   <li>生效以后的字典要自洽：启用的地级、县级的上级必须存在、启用、正好高一级。
 *       所以停用一个代码时，它下面启用的下级要在同一份清单里一并停用或者改到别的上级。</li>
 * </ul>
 * 清单不合法时报 {@link RegionErrorCode#REGION_SYNC_INVALID}，提示里说明是哪个代码、哪里不对。
 */
public final class RegionSyncPlanner {

    private static final int MAX_NAME_LENGTH = 64;

    private RegionSyncPlanner() {
    }

    /**
     * @param current 字典现在的全部代码（包括停用的）
     * @param input   清单
     */
    public static RegionSyncPlan plan(Map<String, Region> current, RegionSyncInput input) {
        if (input.entries().size() > RegionSyncInput.MAX_ENTRIES || input.retired().size() > RegionSyncInput.MAX_RETIRED) {
            throw invalid("清单太长");
        }
        if (input.entries().isEmpty() && input.retired().isEmpty()) {
            throw invalid("清单是空的");
        }
        Map<String, RegionSyncInput.Entry> entries = new HashMap<>();
        for (RegionSyncInput.Entry entry : input.entries()) {
            checkEntry(entry, current);
            if (entries.put(entry.code(), normalized(entry)) != null) {
                throw invalid("代码 " + entry.code() + " 在清单里出现了两次");
            }
        }
        Map<String, String> retired = new HashMap<>();
        for (RegionSyncInput.Retire retire : input.retired()) {
            checkRetire(retire, current, entries);
            if (retired.containsKey(retire.code())) {
                throw invalid("代码 " + retire.code() + " 在要停用的清单里出现了两次");
            }
            retired.put(retire.code(), blankToNull(retire.successorCode()));
        }

        List<RegionSyncChange> changes = new ArrayList<>();
        Map<String, Region> after = new HashMap<>(current);
        List<Region> added = new ArrayList<>();
        Set<String> updated = new HashSet<>();

        for (RegionSyncInput.Entry entry : entries.values()) {
            Region old = current.get(entry.code());
            Region now = new Region(entry.code(), entry.name(), entry.level(), entry.parentCode(),
                    RegionStatus.ENABLED, null);
            if (old == null) {
                changes.add(change(now, RegionSyncChangeType.ADDED, null, null));
                added.add(now);
                after.put(now.code(), now);
                continue;
            }
            boolean touched = false;
            if (!old.enabled()) {
                changes.add(change(now, RegionSyncChangeType.REENABLED, old, null));
                touched = true;
            }
            if (!old.name().equals(now.name())) {
                changes.add(change(now, RegionSyncChangeType.RENAMED, old, null));
                touched = true;
            }
            if (!Objects.equals(old.parentCode(), now.parentCode())) {
                changes.add(change(now, RegionSyncChangeType.MOVED, old, null));
                touched = true;
            }
            if (touched) {
                updated.add(now.code());
                after.put(now.code(), now);
            }
        }

        for (Map.Entry<String, String> retire : retired.entrySet()) {
            Region old = current.get(retire.getKey());
            if (!old.enabled() && Objects.equals(old.successorCode(), retire.getValue())) {
                continue;
            }
            disable(old, retire.getValue(), changes, after, updated);
        }
        if (input.full()) {
            for (Region old : current.values()) {
                if (old.enabled() && old.level() != RegionLevel.PROVINCE && !entries.containsKey(old.code())
                        && !retired.containsKey(old.code()) && entries.containsKey(old.parentCode())) {
                    disable(old, null, changes, after, updated);
                }
            }
        }

        checkConsistent(after);
        for (Map.Entry<String, String> retire : retired.entrySet()) {
            String successor = retire.getValue();
            if (successor != null && (!after.containsKey(successor) || !after.get(successor).enabled())) {
                throw invalid("代码 " + retire.getKey() + " 并入的代码 " + successor + " 不存在或者不是启用的");
            }
        }

        changes.sort(Comparator.comparing(RegionSyncChange::regionCode).thenComparing(RegionSyncChange::type));
        added.sort(Comparator.comparing(Region::code));
        List<Region> updatedRows = updated.stream().sorted().map(after::get).toList();
        return new RegionSyncPlan(changes, added, updatedRows);
    }

    private static void disable(Region old, String successor, List<RegionSyncChange> changes,
            Map<String, Region> after, Set<String> updated) {
        Region now = new Region(old.code(), old.name(), old.level(), old.parentCode(), RegionStatus.DISABLED,
                successor);
        changes.add(change(now, RegionSyncChangeType.DISABLED, old, successor));
        after.put(now.code(), now);
        updated.add(now.code());
    }

    private static RegionSyncChange change(Region now, RegionSyncChangeType type, Region old, String successor) {
        return new RegionSyncChange(now.code(), type, now.level(), old == null ? null : old.name(), now.name(),
                old == null ? null : old.parentCode(), now.parentCode(), successor);
    }

    private static void checkEntry(RegionSyncInput.Entry entry, Map<String, Region> current) {
        if (entry == null || entry.code() == null || !entry.code().matches("[0-9]{6}")) {
            throw invalid("行政区划代码要是 6 位数字");
        }
        String code = entry.code();
        if (entry.level() == null) {
            throw invalid("代码 " + code + " 没有写层级");
        }
        if (entry.name() == null || entry.name().isBlank() || entry.name().strip().length() > MAX_NAME_LENGTH) {
            throw invalid("代码 " + code + " 的名称是空的或者太长");
        }
        String parent = blankToNull(entry.parentCode());
        if (entry.level() == RegionLevel.PROVINCE && parent != null) {
            throw invalid("代码 " + code + " 是省级，不应该有上级");
        }
        if (entry.level() != RegionLevel.PROVINCE && (parent == null || !parent.matches("[0-9]{6}"))) {
            throw invalid("代码 " + code + " 没有写上级，或者上级的代码不是 6 位数字");
        }
        if (code.equals(parent)) {
            throw invalid("代码 " + code + " 的上级不能是它自己");
        }
        Region old = current.get(code);
        if (old != null && old.level() != entry.level()) {
            throw invalid("代码 " + code + " 的层级和字典里的不一样");
        }
    }

    private static void checkRetire(RegionSyncInput.Retire retire, Map<String, Region> current,
            Map<String, RegionSyncInput.Entry> entries) {
        if (retire == null || retire.code() == null || !current.containsKey(retire.code())) {
            throw invalid("要停用的代码" + (retire == null || retire.code() == null ? "" : " " + retire.code())
                    + " 在字典里不存在");
        }
        if (entries.containsKey(retire.code())) {
            throw invalid("代码 " + retire.code() + " 既在清单里又在要停用的清单里");
        }
        String successor = blankToNull(retire.successorCode());
        if (successor != null && (!successor.matches("[0-9]{6}") || successor.equals(retire.code()))) {
            throw invalid("代码 " + retire.code() + " 并入的代码不对");
        }
    }

    /** 生效以后：启用的地级、县级的上级必须存在、启用、正好高一级。 */
    private static void checkConsistent(Map<String, Region> after) {
        List<String> codes = new ArrayList<>(after.keySet());
        codes.sort(Comparator.naturalOrder());
        for (String code : codes) {
            Region region = after.get(code);
            if (!region.enabled() || region.level() == RegionLevel.PROVINCE) {
                continue;
            }
            Region parent = after.get(region.parentCode());
            if (parent == null) {
                throw invalid("代码 " + code + " 的上级 " + region.parentCode() + " 不存在");
            }
            if (parent.level() != region.level().parent()) {
                throw invalid("代码 " + code + " 的上级 " + parent.code() + " 层级不对：地级的上级要是省级，县级的上级要是地级");
            }
            if (!parent.enabled()) {
                throw invalid("代码 " + code + " 的上级 " + parent.code() + " 是停用的：停用一个代码时，它下面启用的下级要一并停用或者改到别的上级");
            }
        }
    }

    private static RegionSyncInput.Entry normalized(RegionSyncInput.Entry entry) {
        return new RegionSyncInput.Entry(entry.code(), entry.name().strip(), entry.level(),
                blankToNull(entry.parentCode()));
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text.strip();
    }

    private static BizException invalid(String detail) {
        return new BizException(RegionErrorCode.REGION_SYNC_INVALID,
                RegionErrorCode.REGION_SYNC_INVALID.message() + "：" + detail);
    }
}
