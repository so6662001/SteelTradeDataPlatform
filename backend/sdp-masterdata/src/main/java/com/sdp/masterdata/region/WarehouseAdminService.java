package com.sdp.masterdata.region;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditEvent;
import com.sdp.common.audit.AuditLogger;
import com.sdp.common.audit.AuditValues;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.id.IdGenerator;
import com.sdp.common.paging.KeysetCursor;
import com.sdp.common.paging.KeysetPage;
import com.sdp.common.paging.KeysetSpec;
import com.sdp.masterdata.region.RegionChangeLogEntry.Action;
import com.sdp.masterdata.region.persistence.biz.JdbcRegionChangeLogStore;
import com.sdp.masterdata.region.persistence.biz.JdbcWarehouseStore;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 标准仓库的管理（US-O12、PG-O08）：列表、新增、修改（含启用和停用）、合并。
 *
 * <p>这一批做到“有主数据权限的人直接改，保存即生效并留痕”，没有另一个人复核这一步〔自行决定〕：
 * 原型 master-region.html 是保存即生效，需求 MD-29 列的要复核的对象里没有地区和仓库。
 * 每次变更在同一个业务库事务里写变更日志，事务外面包着审计（先留痕，再动手），提交以后发领域事件。
 *
 * <p>规则（没有写明出处的是〔自行决定〕）：
 * <ul>
 *   <li>所在地区至少选到地级，建好以后不能改：销量、库存的地区口径按仓库所在地（D-20），改了会改变历史数据的归属
 *       （原型的提示）。要调整只能合并或者新建；</li>
 *   <li>同一个地级市里，标准名称和别名归一以后不能重复，由词表的唯一键保证；不同的市可以同名；</li>
 *   <li>改了名称，原来的名称自动留作别名：企业上传的还是旧名称，匹配不能因为改名断掉；</li>
 *   <li>停用：不再作为自动匹配的候选，不能作为合并的目标；名称和别名仍然占着，可以重新启用；
 *       “仓库所在地”的查询不受影响；</li>
 *   <li>合并：只允许同一个地级市里的仓库，目标必须是启用的（原型：跨市合并会改变历史数据的地区归属，不提供）。
 *       被合并仓库的名称和别名全部迁到目标仓库的别名里，被合并的仓库变成“已合并”，不能撤销；</li>
 *   <li>疑似重复只是标记，不拦保存，判断办法见 {@link WarehouseDuplicates}。</li>
 * </ul>
 */
public class WarehouseAdminService {

    /** 关键字最多先找出多少个候选仓库，再在里面筛选和翻页。 */
    public static final int MAX_KEYWORD_CANDIDATES = 500;
    public static final int MAX_PAGE_SIZE = 100;

    static final String AUDIT_OBJECT_TYPE = "WAREHOUSE";

    private static final KeysetSpec ORDER = KeysetSpec.ascending("warehouse_code");
    /** 新增时市内序号被别人同时占了，最多重试几次。 */
    private static final int INSERT_ATTEMPTS = 5;

    private final JdbcWarehouseStore warehouses;
    private final RegionDirectory regions;
    private final JdbcRegionChangeLogStore changeLogs;
    private final TransactionTemplate bizTransaction;
    private final IdGenerator idGenerator;
    private final AuditLogger auditLogger;
    private final ApplicationEventPublisher events;

    public WarehouseAdminService(JdbcWarehouseStore warehouses, RegionDirectory regions,
            JdbcRegionChangeLogStore changeLogs, TransactionTemplate bizTransaction, IdGenerator idGenerator,
            AuditLogger auditLogger, ApplicationEventPublisher events) {
        this.warehouses = warehouses;
        this.regions = regions;
        this.changeLogs = changeLogs;
        this.bizTransaction = bizTransaction;
        this.idGenerator = idGenerator;
        this.auditLogger = auditLogger;
        this.events = events;
    }

    // ---------------------------------------------------------------- 查询

    /** 一个标准仓库，已合并的也查得到。 */
    public WarehouseView get(long warehouseId) {
        return views(List.of(require(warehouseId))).get(0);
    }

    public WarehouseCommands.Page list(WarehouseCommands.Query query) {
        if (query.pageSize() < 1 || query.pageSize() > MAX_PAGE_SIZE) {
            throw new BizException(CommonErrorCode.INVALID_FIELD_FORMAT);
        }
        JdbcWarehouseStore.Scope scope = null;
        String regionCode = null;
        if (query.regionCode() != null && !query.regionCode().isBlank()) {
            Region region = regions.find(query.regionCode())
                    .orElseThrow(() -> new BizException(RegionErrorCode.REGION_NOT_FOUND));
            scope = JdbcWarehouseStore.Scope.of(region.level());
            regionCode = region.code();
        }
        List<Long> ids = null;
        boolean truncated = false;
        String keyword = WarehouseNames.clean(query.keyword());
        if (!keyword.isEmpty()) {
            ids = warehouses.idsByKeyword(WarehouseNames.normalize(keyword), keyword.toUpperCase(Locale.ROOT),
                    MAX_KEYWORD_CANDIDATES + 1);
            if (ids.size() > MAX_KEYWORD_CANDIDATES) {
                truncated = true;
                ids = ids.subList(0, MAX_KEYWORD_CANDIDATES);
            }
        }
        String afterCode = query.cursor() == null ? ""
                : (String) KeysetCursor.decode(query.cursor(), String.class).get(0);
        List<Warehouse> rows = warehouses.page(new JdbcWarehouseStore.Filter(scope, regionCode, query.status(),
                query.suspectedOnly(), ids), afterCode, ORDER.fetchSize(query.pageSize()));
        KeysetPage<Warehouse> page = ORDER.page(rows, query.pageSize(), row -> List.of(row.warehouseCode()));
        return new WarehouseCommands.Page(views(page.items()), page.nextCursor(), truncated);
    }

    public WarehouseCommands.Summary summary() {
        JdbcWarehouseStore.Counts counts = warehouses.counts();
        return new WarehouseCommands.Summary(counts.byStatus().get(WarehouseStatus.ENABLED),
                counts.byStatus().get(WarehouseStatus.DISABLED), counts.byStatus().get(WarehouseStatus.MERGED),
                counts.suspected(), warehouses.aliasCount());
    }

    // ---------------------------------------------------------------- 新增

    public WarehouseView create(WarehouseCommands.Create command) {
        Operator operator = Operator.current();
        String name = requireName(command.name());
        String address = optionalAddress(command.address());
        WarehouseStatus status = editable(command.status() == null ? WarehouseStatus.ENABLED : command.status());
        Region city = regions.find(command.cityCode()).filter(r -> r.level() == RegionLevel.CITY && r.enabled())
                .orElseThrow(() -> new BizException(RegionErrorCode.REGION_NOT_USABLE));
        Region district = null;
        if (command.districtCode() != null && !command.districtCode().isBlank()) {
            district = regions.find(command.districtCode())
                    .filter(r -> r.level() == RegionLevel.DISTRICT && r.enabled()
                            && city.code().equals(r.parentCode()))
                    .orElseThrow(() -> new BizException(RegionErrorCode.REGION_NOT_USABLE));
        }
        long warehouseId = idGenerator.nextId();
        Map<String, Word> words = desiredWords(name, command.aliases(), Map.of(), null);
        rejectConflicts(city.code(), words.keySet(), warehouseId);
        String addressNorm = WarehouseNames.normalizeAddress(address);
        String districtCode = district == null ? null : district.code();
        List<String> aliasTexts = aliasTexts(words);

        AuditEvent event = AuditEvent.of(AuditAction.MASTER_DATA_CHANGE).object(AUDIT_OBJECT_TYPE, warehouseId)
                .summary("新增标准仓库")
                .after(AuditValues.builder().put("名称", name).put("所在地级", city.code())
                        .put("所在县级", districtCode).put("地址", address).putCodes("别名", aliasTexts)
                        .put("状态", status).build())
                .build();
        Warehouse created = auditLogger.call(event, operation -> insertWithRetry(warehouseId, name, city,
                districtCode, address, addressNorm, status, words, operator));
        events.publishEvent(new RegionWarehouseEvent.WarehouseChanged(created.warehouseId(), created.warehouseCode(),
                created.cityCode(), Action.CREATE));
        return get(warehouseId);
    }

    private Warehouse insertWithRetry(long warehouseId, String name, Region city, String districtCode,
            String address, String addressNorm, WarehouseStatus status, Map<String, Word> words,
            Operator operator) {
        for (int attempt = 1; ; attempt++) {
            try {
                return bizTransaction.execute(tx -> {
                    int seq = warehouses.nextCitySeq(city.code());
                    String code = String.format(Locale.ROOT, "WH-%s-%03d", city.code(), seq);
                    Long dupOf = status == WarehouseStatus.ENABLED ? WarehouseDuplicates.find(warehouseId,
                            addressNorm, warehouses.enabledAddresses(city.code())).orElse(null) : null;
                    Warehouse row = new Warehouse(warehouseId, code, name, city.parentCode(), city.code(),
                            districtCode, address, status, dupOf, null, null);
                    warehouses.insert(row, seq, addressNorm, operator.userId());
                    warehouses.insertAliases(newAliasRows(warehouseId, city.code(), words.values()),
                            operator.userId());
                    log(row, Action.CREATE, "新增标准仓库（" + code + "），别名 " + (words.size() - 1) + " 个"
                            + (status == WarehouseStatus.DISABLED ? "，状态为停用" : ""),
                            dupOf == null ? null : "地址和同市另一个启用的仓库基本一样，已标成疑似重复", operator);
                    return row;
                });
            } catch (DuplicateKeyException e) {
                // 撞的是词表的唯一键：别人刚占了同一个名称或别名。撞的是市内序号：别人同时在这个市新增，重试
                rejectConflicts(city.code(), words.keySet(), warehouseId);
                if (attempt >= INSERT_ATTEMPTS) {
                    throw new BizException(CommonErrorCode.STATE_CONFLICT, "这个地级市里同时有别人在新增仓库，请稍后再试", e);
                }
            }
        }
    }

    // ---------------------------------------------------------------- 修改、启用、停用

    public WarehouseView update(long warehouseId, WarehouseCommands.Update command) {
        Operator operator = Operator.current();
        Warehouse old = require(warehouseId);
        if (old.merged()) {
            throw new BizException(RegionErrorCode.WAREHOUSE_MERGED);
        }
        String name = requireName(command.name());
        String address = optionalAddress(command.address());
        WarehouseStatus status = editable(command.status());
        String addressNorm = WarehouseNames.normalizeAddress(address);

        Map<String, WarehouseAlias> existing = new LinkedHashMap<>();
        for (WarehouseAlias word : warehouses.aliasesOf(List.of(warehouseId))) {
            existing.put(word.aliasNorm(), word);
        }
        Map<String, Word> desired = desiredWords(name, command.aliases(), existing, old.name());
        Set<String> added = new HashSet<>(desired.keySet());
        added.removeAll(existing.keySet());
        rejectConflicts(old.cityCode(), added, warehouseId);

        List<String> oldAliases = existing.values().stream().filter(w -> w.kind() == WarehouseAlias.Kind.ALIAS)
                .map(WarehouseAlias::alias).toList();
        List<String> newAliases = aliasTexts(desired);
        boolean statusChanged = old.status() != status;
        List<String> changed = new ArrayList<>();
        if (!old.name().equals(name)) {
            changed.add("名称由“" + old.name() + "”改为“" + name + "”");
        }
        if (!old.address().equals(address)) {
            changed.add("改了地址");
        }
        if (!oldAliases.equals(newAliases)) {
            changed.add("别名由 " + oldAliases.size() + " 个改为 " + newAliases.size() + " 个");
        }
        Action action = statusChanged && changed.isEmpty()
                ? (status == WarehouseStatus.ENABLED ? Action.ENABLE : Action.DISABLE) : Action.UPDATE;
        if (statusChanged) {
            changed.add(status == WarehouseStatus.ENABLED ? "重新启用" : "停用");
        }
        String content = changed.isEmpty() ? "保存，内容没有变化" : String.join("；", changed);
        String impact = !statusChanged ? null : status == WarehouseStatus.DISABLED
                ? "不再作为自动匹配的候选，不能作为合并的目标；名称和别名仍然占着" : "重新作为自动匹配的候选";

        AuditEvent event = AuditEvent.of(AuditAction.MASTER_DATA_CHANGE).object(AUDIT_OBJECT_TYPE, warehouseId)
                .summary(action == Action.UPDATE ? "修改标准仓库" : action == Action.ENABLE ? "启用标准仓库" : "停用标准仓库")
                .before(AuditValues.builder().put("名称", old.name()).put("地址", old.address())
                        .putCodes("别名", oldAliases).put("状态", old.status()).build())
                .after(AuditValues.builder().put("名称", name).put("地址", address).putCodes("别名", newAliases)
                        .put("状态", status).build())
                .build();
        auditLogger.run(event, operation -> bizTransaction.executeWithoutResult(tx -> {
            if (warehouses.update(warehouseId, old.status(), name, address, addressNorm, status,
                    operator.userId()) == 0) {
                throw new BizException(RegionErrorCode.WAREHOUSE_STATE_CHANGED);
            }
            try {
                saveWords(warehouseId, old.cityCode(), existing, desired, operator);
            } catch (DuplicateKeyException e) {
                throw new BizException(RegionErrorCode.WAREHOUSE_NAME_CONFLICT,
                        RegionErrorCode.WAREHOUSE_NAME_CONFLICT.message(), e);
            }
            refreshDuplicateMarks(old, status, addressNorm);
            log(new Warehouse(warehouseId, old.warehouseCode(), name, old.provinceCode(), old.cityCode(),
                    old.districtCode(), address, status, null, null, null), action, content, impact, operator);
        }));
        events.publishEvent(new RegionWarehouseEvent.WarehouseChanged(warehouseId, old.warehouseCode(),
                old.cityCode(), action));
        return get(warehouseId);
    }

    /** 自己的疑似重复标记重新算；指着自己的那些标记，在自己停用或者改了地址以后去掉。 */
    private void refreshDuplicateMarks(Warehouse old, WarehouseStatus status, String addressNorm) {
        Long dupOf = status == WarehouseStatus.ENABLED ? WarehouseDuplicates.find(old.warehouseId(), addressNorm,
                warehouses.enabledAddresses(old.cityCode())).orElse(null) : null;
        if (!Objects.equals(dupOf, old.dupOfId())) {
            warehouses.setDupOf(old.warehouseId(), dupOf);
        }
        boolean addressChanged = !WarehouseNames.normalizeAddress(old.address()).equals(addressNorm);
        if (status == WarehouseStatus.DISABLED || addressChanged) {
            warehouses.clearDupOf(old.cityCode(), old.warehouseId());
        }
    }

    private void saveWords(long warehouseId, String cityCode, Map<String, WarehouseAlias> existing,
            Map<String, Word> desired, Operator operator) {
        List<Long> removed = new ArrayList<>();
        for (WarehouseAlias word : existing.values()) {
            Word want = desired.get(word.aliasNorm());
            if (want == null) {
                removed.add(word.aliasId());
            } else if (!want.text().equals(word.alias()) || want.kind() != word.kind()
                    || want.source() != word.source()) {
                warehouses.updateAlias(new WarehouseAlias(word.aliasId(), warehouseId, cityCode, want.text(),
                        word.aliasNorm(), want.kind(), want.source()));
            }
        }
        if (!removed.isEmpty()) {
            warehouses.deleteAliases(removed);
        }
        List<Word> added = desired.entrySet().stream().filter(e -> !existing.containsKey(e.getKey()))
                .map(Map.Entry::getValue).toList();
        if (!added.isEmpty()) {
            warehouses.insertAliases(newAliasRows(warehouseId, cityCode, added), operator.userId());
        }
    }

    // ---------------------------------------------------------------- 合并

    public WarehouseCommands.MergePreview previewMerge(long sourceId, long targetId) {
        Warehouse[] pair = checkMerge(sourceId, targetId);
        List<WarehouseView> views = views(List.of(pair[0], pair[1]));
        return new WarehouseCommands.MergePreview(views.get(0), views.get(1),
                warehouses.aliasesOf(List.of(sourceId)).size());
    }

    /** 把 sourceId 合并到 targetId，返回合并以后的目标仓库。 */
    public WarehouseView merge(long sourceId, long targetId) {
        Operator operator = Operator.current();
        Warehouse[] pair = checkMerge(sourceId, targetId);
        Warehouse source = pair[0];
        Warehouse target = pair[1];
        int wordCount = warehouses.aliasesOf(List.of(sourceId)).size();

        AuditEvent event = AuditEvent.of(AuditAction.MASTER_DATA_CHANGE).object(AUDIT_OBJECT_TYPE, sourceId)
                .summary("合并标准仓库")
                .before(AuditValues.builder().put("名称", source.name()).put("状态", source.status()).build())
                .after(AuditValues.builder().put("状态", WarehouseStatus.MERGED).put("合并到", target.warehouseCode())
                        .put("迁移的名称和别名", wordCount).build())
                .build();
        int moved = auditLogger.call(event, operation -> bizTransaction.execute(tx -> {
            if (warehouses.markMerged(sourceId, targetId, operator.userId()) == 0) {
                throw new BizException(RegionErrorCode.WAREHOUSE_MERGED);
            }
            if (warehouses.touchEnabled(targetId, operator.userId()) == 0) {
                throw new BizException(RegionErrorCode.WAREHOUSE_MERGE_TARGET_UNAVAILABLE);
            }
            int count = warehouses.moveAliases(sourceId, targetId);
            warehouses.repointMerged(source.cityCode(), sourceId, targetId);
            warehouses.clearDupOf(source.cityCode(), sourceId);
            log(source, Action.MERGE, "合并到“" + target.name() + "”（" + target.warehouseCode() + "），名称和别名 "
                    + count + " 个迁入目标仓库的别名", "同一个地级市里合并，地区口径不变；合并不能撤销", operator);
            return count;
        }));
        events.publishEvent(new RegionWarehouseEvent.WarehouseMerged(sourceId, targetId, source.cityCode(), moved));
        return get(targetId);
    }

    /** 能不能合并。返回被合并的仓库和目标仓库。 */
    private Warehouse[] checkMerge(long sourceId, long targetId) {
        Warehouse source = require(sourceId);
        Warehouse target = require(targetId);
        if (source.merged()) {
            throw new BizException(RegionErrorCode.WAREHOUSE_MERGED);
        }
        if (sourceId == targetId) {
            throw new BizException(RegionErrorCode.WAREHOUSE_MERGE_TARGET_UNAVAILABLE);
        }
        if (!source.cityCode().equals(target.cityCode())) {
            throw new BizException(RegionErrorCode.WAREHOUSE_MERGE_CROSS_CITY);
        }
        if (!target.enabled()) {
            throw new BizException(RegionErrorCode.WAREHOUSE_MERGE_TARGET_UNAVAILABLE);
        }
        return new Warehouse[] {source, target};
    }

    // ---------------------------------------------------------------- 公共

    private Warehouse require(long warehouseId) {
        return warehouses.find(warehouseId)
                .orElseThrow(() -> new BizException(RegionErrorCode.WAREHOUSE_NOT_FOUND));
    }

    private void log(Warehouse row, Action action, String content, String impact, Operator operator) {
        changeLogs.insert(new RegionChangeLogEntry(idGenerator.nextId(), RegionChangeLogEntry.ObjectType.WAREHOUSE,
                Long.toString(row.warehouseId()), row.name(), action, content, impact, operator.name(), null),
                operator.userId());
    }

    /** 给一批仓库配上所在地区和别名：地区、词表各查一次。 */
    private List<WarehouseView> views(List<Warehouse> rows) {
        if (rows.isEmpty()) {
            return List.of();
        }
        Set<String> codes = new HashSet<>();
        for (Warehouse row : rows) {
            codes.add(row.provinceCode());
            codes.add(row.cityCode());
            if (row.districtCode() != null) {
                codes.add(row.districtCode());
            }
        }
        Map<String, Region> found = regions.findAll(codes);
        Map<Long, List<String>> aliases = new HashMap<>();
        for (WarehouseAlias word : warehouses.aliasesOf(rows.stream().map(Warehouse::warehouseId).toList())) {
            if (word.kind() == WarehouseAlias.Kind.ALIAS) {
                aliases.computeIfAbsent(word.warehouseId(), id -> new ArrayList<>()).add(word.alias());
            }
        }
        List<WarehouseView> views = new ArrayList<>(rows.size());
        for (Warehouse row : rows) {
            Region city = Optional.ofNullable(found.get(row.cityCode())).orElseThrow(
                    () -> new IllegalStateException("标准仓库 " + row.warehouseCode() + " 所在的地级代码不在字典里"));
            views.add(new WarehouseView(row, found.get(row.provinceCode()), city,
                    row.districtCode() == null ? null : found.get(row.districtCode()),
                    aliases.getOrDefault(row.warehouseId(), List.of())));
        }
        return views;
    }

    /** 词表里要有的一个词。 */
    private record Word(String text, WarehouseAlias.Kind kind, WarehouseAlias.Source source) {
    }

    /**
     * 一个仓库的词表应该是什么样：标准名称一个，加上别名。按归一以后的词去重；和标准名称一样的别名不要。
     *
     * @param existing 现在的词（归一以后的词到条目），用来保留别名原来的来历；新增时是空的
     * @param oldName  原来的标准名称；改了名称时它自动留作别名。新增时为 null
     */
    private static Map<String, Word> desiredWords(String name, List<String> aliases,
            Map<String, WarehouseAlias> existing, String oldName) {
        Map<String, Word> words = new LinkedHashMap<>();
        String nameNorm = WarehouseNames.normalize(name);
        words.put(nameNorm, new Word(name, WarehouseAlias.Kind.NAME, WarehouseAlias.Source.STANDARD));
        List<String> texts = aliases == null ? List.of() : aliases;
        if (texts.size() > WarehouseCommands.MAX_ALIASES) {
            throw new BizException(CommonErrorCode.INVALID_FIELD_FORMAT, "别名太多");
        }
        for (String raw : texts) {
            String text = WarehouseNames.clean(raw);
            String norm = WarehouseNames.normalize(text);
            if (norm.isEmpty() || text.length() > WarehouseCommands.MAX_NAME_LENGTH) {
                throw new BizException(CommonErrorCode.INVALID_FIELD_FORMAT, "别名是空的或者太长");
            }
            WarehouseAlias had = existing.get(norm);
            WarehouseAlias.Source source = had != null && had.kind() == WarehouseAlias.Kind.ALIAS ? had.source()
                    : WarehouseAlias.Source.MANUAL;
            words.putIfAbsent(norm, new Word(text, WarehouseAlias.Kind.ALIAS, source));
        }
        if (oldName != null) {
            words.putIfAbsent(WarehouseNames.normalize(oldName),
                    new Word(oldName, WarehouseAlias.Kind.ALIAS, WarehouseAlias.Source.RENAME));
        }
        return words;
    }

    private static List<String> aliasTexts(Map<String, Word> words) {
        return words.values().stream().filter(w -> w.kind() == WarehouseAlias.Kind.ALIAS).map(Word::text).toList();
    }

    private List<WarehouseAlias> newAliasRows(long warehouseId, String cityCode, Iterable<Word> words) {
        List<WarehouseAlias> rows = new ArrayList<>();
        for (Word word : words) {
            rows.add(new WarehouseAlias(idGenerator.nextId(), warehouseId, cityCode, word.text(),
                    WarehouseNames.normalize(word.text()), word.kind(), word.source()));
        }
        return rows;
    }

    /** 同一个地级市里，这些词已经被别的仓库占了的，报“名称或别名重复”，说明是哪个词、被哪个仓库占着。 */
    private void rejectConflicts(String cityCode, Set<String> norms, long selfId) {
        if (norms.isEmpty()) {
            return;
        }
        List<WarehouseAlias> taken = warehouses.findInCity(cityCode, norms).stream()
                .filter(word -> word.warehouseId() != selfId).toList();
        if (taken.isEmpty()) {
            return;
        }
        WarehouseAlias first = taken.get(0);
        String owner = warehouses.find(first.warehouseId()).map(Warehouse::name).orElse("另一个仓库");
        throw new BizException(RegionErrorCode.WAREHOUSE_NAME_CONFLICT, "同一个地级市里“" + first.alias() + "”已经是“"
                + owner + "”的" + (first.kind() == WarehouseAlias.Kind.NAME ? "标准名称" : "别名"));
    }

    private static String requireName(String raw) {
        String name = WarehouseNames.clean(raw);
        if (WarehouseNames.normalize(name).isEmpty()) {
            throw new BizException(CommonErrorCode.REQUIRED_FIELD_MISSING);
        }
        if (name.length() > WarehouseCommands.MAX_NAME_LENGTH) {
            throw new BizException(CommonErrorCode.INVALID_FIELD_FORMAT);
        }
        return name;
    }

    private static String optionalAddress(String raw) {
        String address = WarehouseNames.clean(raw);
        if (address.length() > WarehouseCommands.MAX_ADDRESS_LENGTH) {
            throw new BizException(CommonErrorCode.INVALID_FIELD_FORMAT);
        }
        return address;
    }

    /** 新增、修改时只能选启用或停用；已合并只能由合并操作得到。 */
    private static WarehouseStatus editable(WarehouseStatus status) {
        if (status == null) {
            throw new BizException(CommonErrorCode.REQUIRED_FIELD_MISSING);
        }
        if (status == WarehouseStatus.MERGED) {
            throw new BizException(CommonErrorCode.INVALID_FIELD_FORMAT);
        }
        return status;
    }
}
