package com.sdp.masterdata.region;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditEvent;
import com.sdp.common.audit.AuditLogger;
import com.sdp.common.audit.AuditValues;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.id.IdGenerator;
import com.sdp.common.paging.KeysetPage;
import com.sdp.masterdata.region.persistence.biz.JdbcRegionChangeLogStore;
import com.sdp.masterdata.region.persistence.biz.JdbcRegionStore;
import com.sdp.masterdata.region.persistence.biz.JdbcRegionSyncStore;
import com.sdp.masterdata.region.persistence.biz.JdbcWarehouseStore;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 同步行政区划（PG-O08）：拿一份官方清单和字典比对，列出差异，确认以后生效，并留下批次和逐条的变更记录。
 *
 * <p>初始数据是凭记忆整理的省级、地级代码，没有对照官方文件核对过；这里就是以后用官方文件校正它的入口：
 * 代码不变，名称和上级按清单改，清单里没有的只停用、不删除（规则见 {@link RegionSyncPlanner}）。
 * 比对不改数据；生效在一个事务里做完，两个人同时生效时只有一个成功。
 *
 * <p>这一批做到“有主数据权限的人比对、确认、直接生效并留痕”，没有另一个人复核这一步〔自行决定〕：
 * 需求 MD-29 列的要复核的对象里没有地区和仓库，PG-O08 也没有复核的区块。
 */
public class RegionSyncService {

    /** 比对结果里最多带多少条逐条的变化。 */
    public static final int MAX_PREVIEW_CHANGES = 500;

    static final String AUDIT_OBJECT_TYPE = "REGION_SYNC";

    private final JdbcRegionStore regions;
    private final JdbcRegionSyncStore syncs;
    private final JdbcWarehouseStore warehouses;
    private final JdbcRegionChangeLogStore changeLogs;
    private final TransactionTemplate bizTransaction;
    private final IdGenerator idGenerator;
    private final AuditLogger auditLogger;
    private final ApplicationEventPublisher events;

    public RegionSyncService(JdbcRegionStore regions, JdbcRegionSyncStore syncs, JdbcWarehouseStore warehouses,
            JdbcRegionChangeLogStore changeLogs, TransactionTemplate bizTransaction, IdGenerator idGenerator,
            AuditLogger auditLogger, ApplicationEventPublisher events) {
        this.regions = regions;
        this.syncs = syncs;
        this.warehouses = warehouses;
        this.changeLogs = changeLogs;
        this.bizTransaction = bizTransaction;
        this.idGenerator = idGenerator;
        this.auditLogger = auditLogger;
        this.events = events;
    }

    /**
     * 比对的结果。
     *
     * @param baseSyncId      比对时字典所在的批次，生效时要原样带上
     * @param plan            要做的变化
     * @param warehouseCounts 有变化的地区里各有多少个标准仓库（没有仓库的不在里面），影响评估用
     */
    public record Preview(long baseSyncId, RegionSyncPlan plan, Map<String, Integer> warehouseCounts) {
    }

    /** 比对，不改任何数据。 */
    public Preview preview(RegionSyncInput input) {
        RegionSyncBatch base = latest();
        RegionSyncPlan plan = RegionSyncPlanner.plan(regions.loadAll(), input);
        List<RegionSyncChange> shown = plan.changes().subList(0,
                Math.min(plan.changes().size(), MAX_PREVIEW_CHANGES));
        return new Preview(base.syncId(), plan, warehouseCounts(shown));
    }

    /**
     * 生效。
     *
     * @param input      和比对时一样的清单
     * @param baseSyncId 比对时返回的批次标识；比对以后字典被同步过的，报“请重新比对”
     * @return 新生成的批次
     */
    public RegionSyncBatch apply(RegionSyncInput input, long baseSyncId) {
        Operator operator = Operator.current();
        String version = requireText(input.version(), 32);
        String sourceNote = requireText(input.sourceNote(), 200);
        RegionSyncBatch base = latest();
        if (base.syncId() != baseSyncId) {
            throw new BizException(RegionErrorCode.REGION_SYNC_STALE);
        }
        RegionSyncPlan plan = RegionSyncPlanner.plan(regions.loadAll(), input);
        if (plan.isEmpty()) {
            throw new BizException(RegionErrorCode.REGION_SYNC_NO_CHANGE);
        }
        long syncId = idGenerator.nextId();
        RegionSyncBatch batch = new RegionSyncBatch(syncId, base.syncSeq() + 1, version, RegionSyncOrigin.IMPORT,
                sourceNote, plan.count(RegionSyncChangeType.ADDED), plan.count(RegionSyncChangeType.RENAMED),
                plan.count(RegionSyncChangeType.MOVED), plan.count(RegionSyncChangeType.DISABLED),
                plan.count(RegionSyncChangeType.REENABLED), operator.name(), null);
        String content = "同步行政区划到“" + version + "”：" + countsText(batch);
        String impact = impactText(plan);

        AuditEvent event = AuditEvent.of(AuditAction.MASTER_DATA_CHANGE).object(AUDIT_OBJECT_TYPE, syncId)
                .summary(content).reason(sourceNote)
                .before(AuditValues.builder().put("版本", base.version()).put("批次", base.syncId()).build())
                .after(AuditValues.builder().put("版本", version).put("批次", syncId)
                        .put("新增", batch.addedCount()).put("更名", batch.renamedCount())
                        .put("改上级", batch.movedCount()).put("停用", batch.disabledCount())
                        .put("重新启用", batch.reenabledCount()).build())
                .build();
        auditLogger.run(event, operation -> bizTransaction.executeWithoutResult(status -> {
            try {
                syncs.insert(batch, operator.userId());
            } catch (DuplicateKeyException e) {
                throw new BizException(RegionErrorCode.REGION_SYNC_STALE, RegionErrorCode.REGION_SYNC_STALE.message(), e);
            }
            regions.insert(plan.added(), syncId);
            regions.update(plan.updated(), syncId);
            syncs.insertItems(syncId, plan.changes());
            changeLogs.insert(new RegionChangeLogEntry(idGenerator.nextId(), RegionChangeLogEntry.ObjectType.REGION,
                    Long.toString(syncId), "行政区划", RegionChangeLogEntry.Action.SYNC, content, impact,
                    operator.name(), null), operator.userId());
        }));
        events.publishEvent(new RegionWarehouseEvent.RegionSynced(syncId, version, plan.changes().size(),
                batch.disabledCount()));
        return syncs.find(syncId).orElse(batch);
    }

    /** 历次同步的批次，从新到旧。 */
    public KeysetPage<RegionSyncBatch> batches(String cursor, int pageSize) {
        return syncs.page(cursor, pageSize);
    }

    /** 一个批次里逐条的变化，按代码升序。初始数据那一批没有逐条的记录。 */
    public KeysetPage<RegionSyncChange> changes(long syncId, String cursor, int pageSize) {
        return syncs.itemPage(syncId, cursor, pageSize);
    }

    private RegionSyncBatch latest() {
        return syncs.latest()
                .orElseThrow(() -> new IllegalStateException("行政区划的初始数据还没有执行（迁移脚本 V46）"));
    }

    /** 有变化的地区里各有多少个标准仓库，按层级分三次查。 */
    private Map<String, Integer> warehouseCounts(List<RegionSyncChange> changes) {
        Map<String, Integer> counts = new HashMap<>();
        for (RegionLevel level : RegionLevel.values()) {
            List<String> codes = new ArrayList<>();
            for (RegionSyncChange change : changes) {
                if (change.level() == level && change.type() != RegionSyncChangeType.ADDED) {
                    codes.add(change.regionCode());
                }
            }
            if (!codes.isEmpty()) {
                counts.putAll(warehouses.countByRegion(JdbcWarehouseStore.Scope.of(level), codes));
            }
        }
        return counts;
    }

    /** 停用的地区里还有标准仓库的，写进影响评估：仓库仍然指着原来的代码，要人去看要不要处理。 */
    private String impactText(RegionSyncPlan plan) {
        List<RegionSyncChange> disabled = plan.changes().stream()
                .filter(change -> change.type() == RegionSyncChangeType.DISABLED).toList();
        if (disabled.isEmpty()) {
            return null;
        }
        Map<String, Integer> counts = warehouseCounts(disabled);
        int total = counts.values().stream().mapToInt(Integer::intValue).sum();
        return total == 0 ? "停用的地区里没有标准仓库"
                : "停用的地区里有 " + counts.size() + " 个还有标准仓库（共 " + total + " 个），仓库仍然指着原来的代码";
    }

    static String countsText(RegionSyncBatch batch) {
        return "新增 " + batch.addedCount() + "、更名 " + batch.renamedCount() + "、改上级 " + batch.movedCount()
                + "、停用 " + batch.disabledCount() + "、重新启用 " + batch.reenabledCount();
    }

    private static String requireText(String text, int maxLength) {
        if (text == null || text.isBlank()) {
            throw new BizException(CommonErrorCode.REQUIRED_FIELD_MISSING);
        }
        String cleaned = text.strip();
        if (cleaned.length() > maxLength) {
            throw new BizException(CommonErrorCode.INVALID_FIELD_FORMAT);
        }
        return cleaned;
    }
}
