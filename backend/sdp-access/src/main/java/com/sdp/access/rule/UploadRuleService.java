package com.sdp.access.rule;

import com.sdp.access.AccessTime;
import com.sdp.access.rule.persistence.biz.JdbcUploadRuleStore;
import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditEvent;
import com.sdp.common.audit.AuditLogger;
import com.sdp.common.audit.AuditValues;
import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.Permissions;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.error.BizException;
import com.sdp.common.id.IdGenerator;
import com.sdp.common.paging.KeysetCursor;
import com.sdp.common.paging.KeysetPage;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.IntSupplier;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.support.TransactionOperations;

/**
 * 企业自己设置上传条件规则（US-D11、US-D12、US-D13；PG-D04）：看现在执行的规则、改草稿、试算、保存成新版本、
 * 取消待生效的版本、看历史版本、回滚。
 *
 * <p>规则：
 * <ul>
 *   <li>权限点是“上传条件规则”（PRD 01 第 3.4 节）：看要查看权限，改草稿、试算、保存、取消、回滚要操作权限。
 *       企业只取登录态里的，别家的版本按“没有”报 3960；</li>
 *   <li>销售和库存各一套规则，各有各的版本（DN-20）；不分正式环境和沙箱环境〔自行决定〕；</li>
 *   <li>状态照 SM-09（{@link UploadRuleStateMachine}）。一种数据类型同时最多一份“没定下来的”：要么一份草稿，
 *       要么一个待生效的版本。有待生效的版本时不能改草稿、不能回滚（3965），要先取消它〔自行决定〕；</li>
 *   <li>保存前必须试算（DN-24）：草稿的内容试算以后又改了的要重新试算（3964）；</li>
 *   <li>每次保存生成一个新版本，版本号在这种数据类型里从 1 往上排，不重用（DN-25）。可以指定生效时间：立即、
 *       明天零点、指定的时刻（要晚于现在，不超过 {@value #MAX_SCHEDULE_DAYS} 天以后，3967）；</li>
 *   <li>和现在执行的规则一模一样的草稿不能保存（3968）——从来没有设过规则的企业除外，它可以把“全量上传”存成第一个版本；</li>
 *   <li>取消待生效只能在生效时间到来以前（3966），取消以后这个版本变回草稿，试算的记录还在；</li>
 *   <li>回滚是拿历史版本的内容生成一份草稿，试算、保存以后成为新版本，不是把旧版本改回生效（SM-09）；
 *       只有已失效的版本能回滚；</li>
 *   <li>改状态都是带条件的更新，没改成报 3963；</li>
 *   <li>改草稿、保存、取消、回滚都留痕（规则变更类的“上传条件规则变更”）；试算不留痕（它不改规则）。
 *       不发通知：PRD 08 第 8 节没有上传条件规则的通知事件。</li>
 * </ul>
 * 平台不向厂家披露企业是否设置了上传条件及其内容（PV-71）：这里的内容只有本企业的人看得到。
 */
public class UploadRuleService {

    /** 审计里的对象类型。对象标识是版本的内部标识。 */
    public static final String OBJECT_VERSION = "UPLOAD_RULE_VERSION";

    public static final int MAX_PAGE_SIZE = 100;

    /** 指定的生效时间最晚是多少天以后。 */
    public static final int MAX_SCHEDULE_DAYS = 365;

    /** 变更说明最多多少个字。 */
    public static final int MAX_NOTE_LENGTH = 200;

    /** “近期有多少天没有可报送的数据”看多少个自然日（DN-119；PRD 08 第 7 节没有把它列成平台参数）。 */
    public static final int NO_DATA_WINDOW_DAYS = 30;

    /** 存进库里的条件最多多少字节（列是 TEXT）。 */
    static final int MAX_CONDITIONS_BYTES = 60_000;

    private static final int MAX_NAME_LENGTH = 64;
    private static final int MAX_ROLE_LENGTH = 32;
    private static final int MAX_SUMMARY_LENGTH = 2000;

    private final JdbcUploadRuleStore versions;
    private final UploadRuleActivator activator;
    private final TransactionOperations bizTransaction;
    private final AuditLogger auditLogger;
    private final IdGenerator idGenerator;
    private final IntSupplier trialLookbackDays;
    private final UploadRuleValueLookup valueLookup;
    private final UploadRuleTrialSource trialSource;
    private final UploadRuleEnterpriseTraits traits;
    private final List<UploadRuleListener> listeners;
    private final Clock clock;

    public UploadRuleService(JdbcUploadRuleStore versions, UploadRuleActivator activator,
            TransactionOperations bizTransaction, AuditLogger auditLogger, IdGenerator idGenerator,
            IntSupplier trialLookbackDays, UploadRuleValueLookup valueLookup, UploadRuleTrialSource trialSource,
            UploadRuleEnterpriseTraits traits, List<UploadRuleListener> listeners, Clock clock) {
        this.versions = versions;
        this.activator = activator;
        this.bizTransaction = bizTransaction;
        this.auditLogger = auditLogger;
        this.idGenerator = idGenerator;
        this.trialLookbackDays = trialLookbackDays;
        this.valueLookup = valueLookup;
        this.trialSource = trialSource;
        this.traits = traits;
        this.listeners = List.copyOf(listeners);
        this.clock = clock;
    }

    /** 保存时选的生效时间。 */
    public enum Timing {
        /** 立即生效。 */
        NOW,
        /** 明天零点生效。 */
        NEXT_DAY,
        /** 指定的时刻生效。 */
        AT
    }

    /**
     * 一个版本和它现在的样子。
     *
     * @param status      按时间算的现在的状态（见 {@link UploadRuleVersion#statusAt}）
     * @param cancellable 现在能不能取消（待生效而且没到生效时间）
     * @param canRollback 现在能不能回滚到它（已失效）
     */
    public record VersionView(UploadRuleVersion version, UploadRuleStatus status, boolean cancellable,
                              boolean canRollback) {
    }

    /**
     * 一种数据类型的规则现在的样子。
     *
     * @param effective    现在执行的版本；从来没有设过规则为 null（全量上传）
     * @param pending      待生效的版本；没有为 null
     * @param draft        草稿；没有为 null
     * @param draftAdded   草稿相对现在执行的规则多出来的条件；没有草稿为空
     * @param draftRemoved 草稿相对现在执行的规则少了的条件；没有草稿为空
     */
    public record Overview(UploadRuleDataType dataType, LocalDateTime now, VersionView effective, VersionView pending,
                           VersionView draft, List<UploadRuleCondition> draftAdded,
                           List<UploadRuleCondition> draftRemoved) {
    }

    /**
     * 一种数据类型能用哪些条件。
     *
     * @param nonSteelOnly 这家企业是不是只经营非钢材
     * @param dims         能用的维度。只经营非钢材的企业没有按品类的规格条件和单笔吨位（US-D04 第 4 条）
     */
    public record Dimensions(UploadRuleDataType dataType, boolean nonSteelOnly, List<UploadRuleDim> dims) {
    }

    /** 登录企业一种数据类型的规则现在的样子。 */
    public Overview overview(UploadRuleDataType dataType) {
        long enterpriseId = enterpriseOf(Permissions.require(Feature.DN_UPLOAD_RULES, AccessLevel.READ));
        requireType(dataType);
        LocalDateTime now = AccessTime.now(clock);
        Optional<UploadRuleVersion> effective = versions.effectiveAt(enterpriseId, dataType, now);
        Optional<UploadRuleVersion> open = versions.open(enterpriseId, dataType);
        UploadRuleVersion pending = open.filter(each -> each.cancellable(now)).orElse(null);
        UploadRuleVersion draft = open.filter(each -> each.status() == UploadRuleStatus.DRAFT).orElse(null);
        UploadRuleConditions.Diff diff = draft == null ? new UploadRuleConditions.Diff(List.of(), List.of())
                : UploadRuleConditions.diff(conditionsOf(effective), draft.conditions());
        return new Overview(dataType, now, effective.map(each -> view(each, now)).orElse(null),
                pending == null ? null : view(pending, now), draft == null ? null : view(draft, now), diff.added(),
                diff.removed());
    }

    /** 登录企业一种数据类型能用哪些条件。 */
    public Dimensions dimensions(UploadRuleDataType dataType) {
        long enterpriseId = enterpriseOf(Permissions.require(Feature.DN_UPLOAD_RULES, AccessLevel.READ));
        requireType(dataType);
        boolean nonSteelOnly = traits.nonSteelOnly(enterpriseId);
        List<UploadRuleDim> dims = new ArrayList<>();
        for (UploadRuleDim dim : UploadRuleDim.values()) {
            if (dim.availableFor(dataType) && !(nonSteelOnly && dim.steelOnly())) {
                dims.add(dim);
            }
        }
        return new Dimensions(dataType, nonSteelOnly, dims);
    }

    /**
     * 改草稿（SM-09：编辑规则）：整份换掉。没有草稿就新建一份。内容和现在的草稿一样时什么都不改，试算的记录也还在。
     * 页面上的“放弃修改”就是拿现在执行的规则的条件来换。
     *
     * @param raw 页面填的条件，还没有整理过
     */
    public UploadRuleVersion putDraft(UploadRuleDataType dataType, List<UploadRuleCondition> raw) {
        CurrentUser user = Permissions.require(Feature.DN_UPLOAD_RULES, AccessLevel.OPERATE);
        long enterpriseId = enterpriseOf(user);
        requireType(dataType);
        List<UploadRuleCondition> conditions = withKnownValues(UploadRuleConditions.normalize(dataType, raw));
        return writeDraft(user, enterpriseId, dataType, conditions, null, UploadRuleAction.EDIT, "修改上传条件规则（"
                + dataType.label() + "）的草稿");
    }

    /**
     * 试算草稿（US-D12）。算完记下“这份内容试算过”，之后才能保存。
     * 已上传数据的来源没有接上时，结果里写明“现在算不了”，照样记“试算过”。
     */
    public UploadRuleTrial trial(UploadRuleDataType dataType) {
        long enterpriseId = enterpriseOf(Permissions.require(Feature.DN_UPLOAD_RULES, AccessLevel.OPERATE));
        requireType(dataType);
        activator.settle(enterpriseId, dataType);
        UploadRuleVersion draft = requireDraft(enterpriseId, dataType);
        LocalDateTime now = AccessTime.now(clock);
        LocalDate yesterday = now.toLocalDate().minusDays(1);
        List<UploadRuleCondition> current = conditionsOf(versions.effectiveAt(enterpriseId, dataType, now));
        UploadRuleConditions.Diff diff = UploadRuleConditions.diff(current, draft.conditions());

        int lookback = trialLookbackDays.getAsInt();
        LocalDate impactFrom = yesterday.minusDays(lookback - 1L);
        Optional<UploadRuleTrialSource.Impact> impact = trialSource.impact(enterpriseId, dataType,
                draft.conditions(), impactFrom, yesterday);
        UploadRuleTrial.ImpactPart impactPart = new UploadRuleTrial.ImpactPart(impact.isPresent(),
                impact.isPresent() ? null : UploadRuleTrial.REASON_NO_SOURCE, lookback, impactFrom, yesterday,
                impact.orElse(null));

        LocalDate windowFrom = yesterday.minusDays(NO_DATA_WINDOW_DAYS - 1L);
        UploadRuleTrial.NoDataPart noDataPart;
        if (traits.noInventoryBusiness(enterpriseId)) {
            noDataPart = new UploadRuleTrial.NoDataPart(true, false, null, NO_DATA_WINDOW_DAYS, windowFrom,
                    yesterday, null);
        } else {
            UploadRuleDataType other = dataType == UploadRuleDataType.SALES ? UploadRuleDataType.INVENTORY
                    : UploadRuleDataType.SALES;
            List<UploadRuleCondition> otherRule = conditionsOf(versions.effectiveAt(enterpriseId, other, now));
            Optional<UploadRuleTrialSource.NoDataDays> noData = trialSource.noDataDays(enterpriseId,
                    dataType == UploadRuleDataType.SALES ? draft.conditions() : otherRule,
                    dataType == UploadRuleDataType.SALES ? otherRule : draft.conditions(), windowFrom, yesterday);
            noDataPart = new UploadRuleTrial.NoDataPart(false, noData.isPresent(),
                    noData.isPresent() ? null : UploadRuleTrial.REASON_NO_SOURCE, NO_DATA_WINDOW_DAYS, windowFrom,
                    yesterday, noData.orElse(null));
        }
        if (!versions.markTrialed(enterpriseId, draft.versionId(), draft.contentDigest(), now)) {
            // 试算的这一会儿草稿被别人改了或者保存了
            throw new BizException(UploadRuleErrorCode.UPLOAD_RULE_CONFLICT);
        }
        return new UploadRuleTrial(dataType, draft.conditions(), diff.added(), diff.removed(), impactPart,
                noDataPart, now);
    }

    /**
     * 保存草稿，生成一个新版本（SM-09：保存并指定将来的生效时间、保存并立即生效）。
     *
     * @param at   指定的生效时刻（东八区）；只有 {@link Timing#AT} 用
     * @param note 变更说明，可以不填
     */
    public UploadRuleVersion save(UploadRuleDataType dataType, Timing timing, LocalDateTime at, String note) {
        CurrentUser user = Permissions.require(Feature.DN_UPLOAD_RULES, AccessLevel.OPERATE);
        long enterpriseId = enterpriseOf(user);
        requireType(dataType);
        String changeNote = trimmed(note);
        if (timing == null || (timing == Timing.AT) != (at != null)
                || (changeNote != null && changeNote.length() > MAX_NOTE_LENGTH)) {
            throw new BizException(UploadRuleErrorCode.UPLOAD_RULE_REQUEST_INVALID);
        }
        activator.settle(enterpriseId, dataType);
        UploadRuleVersion draft = requireDraft(enterpriseId, dataType);
        UploadRuleAction action = timing == Timing.NOW ? UploadRuleAction.SAVE_NOW : UploadRuleAction.SAVE_SCHEDULED;
        UploadRuleStatus status = UploadRuleStateMachine.require(draft.status(), action);
        if (!draft.trialed()) {
            throw new BizException(UploadRuleErrorCode.UPLOAD_RULE_TRIAL_REQUIRED);
        }
        LocalDateTime now = AccessTime.now(clock);
        Optional<UploadRuleVersion> current = versions.effectiveAt(enterpriseId, dataType, now);
        if (current.isPresent() && current.get().versionId() == draft.versionId()) {
            // 读到草稿以后，别人刚把它保存成了立即生效的版本
            throw new BizException(UploadRuleErrorCode.UPLOAD_RULE_CONFLICT);
        }
        // 条件的先后不一样、内容一样的也算没有修改
        UploadRuleConditions.Diff diff = UploadRuleConditions.diff(conditionsOf(current), draft.conditions());
        if (current.isPresent() && diff.isEmpty()) {
            throw new BizException(UploadRuleErrorCode.UPLOAD_RULE_REQUEST_INVALID, "规则没有修改，无需保存");
        }
        LocalDateTime effectiveAt = switch (timing) {
            case NOW -> now;
            case NEXT_DAY -> now.toLocalDate().plusDays(1).atStartOfDay();
            case AT -> at;
        };
        if (timing == Timing.AT && (!at.isAfter(now) || at.isAfter(now.plusDays(MAX_SCHEDULE_DAYS)))) {
            throw new BizException(UploadRuleErrorCode.UPLOAD_RULE_EFFECTIVE_TIME_INVALID);
        }
        if (current.isPresent() && !current.get().effectiveAt().isBefore(effectiveAt)) {
            // 同一毫秒里已经有一个版本生效了：两个版本的生效时间不能一样，不然说不清那一刻执行的是哪个
            throw new BizException(UploadRuleErrorCode.UPLOAD_RULE_CONFLICT);
        }
        int lastNo = versions.maxVersionNo(enterpriseId, dataType);
        boolean first = current.isEmpty();
        UploadRuleVersion saved = new UploadRuleVersion(draft.versionId(), enterpriseId, dataType, lastNo + 1, status,
                draft.conditions(), draft.contentDigest(), draft.trialDigest(), draft.trialedAt(),
                draft.rollbackOfVersionNo(), summaryOf(draft, diff, first), changeNote, effectiveAt, user.userId(),
                nameOf(user), roleOf(user), now, status == UploadRuleStatus.ACTIVE ? now : null, null,
                draft.createdAt(), now);

        AuditEvent event = AuditEvent.of(AuditAction.UPLOAD_RULE_CHANGE).object(OBJECT_VERSION, draft.versionId())
                .summary("保存上传条件规则（" + dataType.label() + "）的新版本，"
                        + (status == UploadRuleStatus.ACTIVE ? "立即生效" : "到时间生效")).build();
        return auditLogger.call(event, op -> {
            try {
                bizTransaction.executeWithoutResult(tx -> {
                    if (!versions.save(saved)) {
                        // 草稿在这一会儿被别人改了、保存了，或者试算的不是现在这一份
                        throw new BizException(UploadRuleErrorCode.UPLOAD_RULE_CONFLICT);
                    }
                    if (status == UploadRuleStatus.ACTIVE) {
                        versions.retireActive(enterpriseId, dataType, saved.versionId(), now);
                    }
                    listeners.forEach(listener -> listener.onSaved(enterpriseId, dataType, first));
                });
            } catch (DuplicateKeyException e) {
                // 版本号撞了：别人刚保存了一个版本
                throw new BizException(UploadRuleErrorCode.UPLOAD_RULE_CONFLICT);
            }
            op.before(current.map(UploadRuleService::versionValues)
                    .orElseGet(() -> AuditValues.builder().put("数据类型", dataType).put("条件", "全量上传").build()));
            op.after(versionValues(saved));
            return saved;
        });
    }

    /** 取消一个待生效的版本（SM-09：待生效 → 草稿）。只能在生效时间到来以前。 */
    public UploadRuleVersion cancel(long versionId) {
        long enterpriseId = enterpriseOf(Permissions.require(Feature.DN_UPLOAD_RULES, AccessLevel.OPERATE));
        UploadRuleVersion current = requireOwn(enterpriseId, versionId);
        UploadRuleStateMachine.require(current.status(), UploadRuleAction.CANCEL);
        if (!current.cancellable(AccessTime.now(clock))) {
            throw new BizException(UploadRuleErrorCode.UPLOAD_RULE_CANCEL_TOO_LATE);
        }
        AuditEvent event = AuditEvent.of(AuditAction.UPLOAD_RULE_CHANGE).object(OBJECT_VERSION, versionId)
                .summary("取消待生效的上传条件规则（" + current.dataType().label() + "）版本").build();
        return auditLogger.call(event, op -> {
            LocalDateTime now = AccessTime.now(clock);
            UploadRuleVersion after = bizTransaction.execute(tx -> {
                if (!versions.cancel(enterpriseId, versionId, now)) {
                    throw new BizException(UploadRuleErrorCode.UPLOAD_RULE_CONFLICT);
                }
                return requireOwn(enterpriseId, versionId);
            });
            op.before(versionValues(current));
            op.after(versionValues(after));
            return after;
        });
    }

    /**
     * 回滚到一个历史版本（SM-09：已失效 → 草稿）：拿它的内容生成一份草稿（已经有草稿就换掉），
     * 试算、保存以后成为一个新版本。旧版本本身不动。
     */
    public UploadRuleVersion rollback(long versionId) {
        CurrentUser user = Permissions.require(Feature.DN_UPLOAD_RULES, AccessLevel.OPERATE);
        long enterpriseId = enterpriseOf(user);
        UploadRuleVersion target = requireOwn(enterpriseId, versionId);
        UploadRuleStateMachine.require(view(target, AccessTime.now(clock)).status(), UploadRuleAction.ROLLBACK);
        return writeDraft(user, enterpriseId, target.dataType(), target.conditions(), target.versionNo(),
                UploadRuleAction.ROLLBACK, "回滚上传条件规则（" + target.dataType().label() + "）到 v"
                        + target.versionNo() + "，生成草稿");
    }

    /**
     * 登录企业一种数据类型已保存的版本（不含草稿），版本号大的在前，键集翻页。
     *
     * @param cursor 上一页给的游标；第一页为 null
     */
    public KeysetPage<VersionView> page(UploadRuleDataType dataType, String cursor, int pageSize) {
        long enterpriseId = enterpriseOf(Permissions.require(Feature.DN_UPLOAD_RULES, AccessLevel.READ));
        if (dataType == null || pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
            throw new BizException(UploadRuleErrorCode.UPLOAD_RULE_REQUEST_INVALID);
        }
        Integer after = cursor == null || cursor.isBlank() ? null
                : (Integer) KeysetCursor.decode(cursor, Integer.class).get(0);
        List<UploadRuleVersion> rows = versions.page(enterpriseId, dataType, after,
                JdbcUploadRuleStore.ORDER.fetchSize(pageSize));
        KeysetPage<UploadRuleVersion> page = JdbcUploadRuleStore.ORDER.page(rows, pageSize,
                row -> List.of(row.versionNo()));
        LocalDateTime now = AccessTime.now(clock);
        return new KeysetPage<>(page.items().stream().map(each -> view(each, now)).toList(), page.nextCursor());
    }

    /** 登录企业自己的一个版本（草稿也行）。 */
    public VersionView version(long versionId) {
        long enterpriseId = enterpriseOf(Permissions.require(Feature.DN_UPLOAD_RULES, AccessLevel.READ));
        return view(requireOwn(enterpriseId, versionId), AccessTime.now(clock));
    }

    private UploadRuleVersion writeDraft(CurrentUser user, long enterpriseId, UploadRuleDataType dataType,
            List<UploadRuleCondition> conditions, Integer rollbackOfVersionNo, UploadRuleAction action,
            String summary) {
        if (UploadRuleConditions.toJson(conditions).getBytes(StandardCharsets.UTF_8).length > MAX_CONDITIONS_BYTES) {
            throw new BizException(UploadRuleErrorCode.UPLOAD_RULE_CONDITION_INVALID, "上传条件不对：条件和取值加起来太多了");
        }
        activator.settle(enterpriseId, dataType);
        Optional<UploadRuleVersion> open = versions.open(enterpriseId, dataType);
        if (open.isPresent() && open.get().status() == UploadRuleStatus.PENDING) {
            throw new BizException(UploadRuleErrorCode.UPLOAD_RULE_PENDING_EXISTS);
        }
        String digest = UploadRuleConditions.digest(conditions);
        if (action == UploadRuleAction.EDIT && open.isPresent() && open.get().contentDigest().equals(digest)) {
            return open.get();
        }
        UploadRuleStatus status = open.isPresent() ? UploadRuleStatus.DRAFT
                : UploadRuleStateMachine.require(null, UploadRuleAction.EDIT);
        LocalDateTime now = AccessTime.now(clock);
        // 取消待生效变回来的草稿上留着原来的版本号、变更摘要，换内容时不动它们，再保存时会重新给
        UploadRuleVersion draft = new UploadRuleVersion(open.map(UploadRuleVersion::versionId)
                .orElseGet(idGenerator::nextId), enterpriseId, dataType, open.map(UploadRuleVersion::versionNo)
                        .orElse(null), status, conditions, digest, null, null, rollbackOfVersionNo,
                open.map(UploadRuleVersion::changeSummary).orElse(null),
                open.map(UploadRuleVersion::changeNote).orElse(null), null, user.userId(), nameOf(user),
                roleOf(user), now, null, null, open.map(UploadRuleVersion::createdAt).orElse(now), now);

        AuditEvent event = AuditEvent.of(AuditAction.UPLOAD_RULE_CHANGE).object(OBJECT_VERSION, draft.versionId())
                .summary(summary).build();
        return auditLogger.call(event, op -> {
            try {
                bizTransaction.executeWithoutResult(tx -> {
                    if (open.isEmpty()) {
                        versions.insertDraft(draft);
                    } else if (!versions.replaceDraft(draft)) {
                        throw new BizException(UploadRuleErrorCode.UPLOAD_RULE_CONFLICT);
                    }
                });
            } catch (DuplicateKeyException e) {
                // 别人刚给这种数据类型建了草稿
                throw new BizException(UploadRuleErrorCode.UPLOAD_RULE_CONFLICT);
            }
            open.ifPresent(before -> op.before(versionValues(before)));
            op.after(versionValues(draft));
            return draft;
        });
    }

    /** 取值在主数据里核对一遍：核对得了的维度，认不得的取值报 3969，名称换成主数据里的。 */
    private List<UploadRuleCondition> withKnownValues(List<UploadRuleCondition> conditions) {
        List<UploadRuleCondition> checked = new ArrayList<>();
        for (UploadRuleCondition each : conditions) {
            Optional<Map<String, String>> known = each.dim().inMasterData()
                    ? valueLookup.known(each.dim(), each.values()) : Optional.empty();
            if (known.isEmpty()) {
                checked.add(each);
                continue;
            }
            List<String> labels = new ArrayList<>();
            for (String value : each.values()) {
                String label = known.get().get(value);
                if (label == null) {
                    throw new BizException(UploadRuleErrorCode.UPLOAD_RULE_CONDITION_INVALID,
                            "上传条件不对：“" + each.dim().label() + "”里有平台不认得的取值");
                }
                labels.add(label.length() <= UploadRuleConditions.MAX_VALUE_LENGTH ? label
                        : label.substring(0, UploadRuleConditions.MAX_VALUE_LENGTH));
            }
            checked.add(new UploadRuleCondition(each.mode(), each.dim(), each.op(), each.values(), labels));
        }
        return List.copyOf(checked);
    }

    private UploadRuleVersion requireDraft(long enterpriseId, UploadRuleDataType dataType) {
        UploadRuleVersion open = versions.open(enterpriseId, dataType)
                .orElseThrow(() -> new BizException(UploadRuleErrorCode.UPLOAD_RULE_DRAFT_NOT_FOUND));
        if (open.status() == UploadRuleStatus.PENDING) {
            throw new BizException(UploadRuleErrorCode.UPLOAD_RULE_PENDING_EXISTS);
        }
        return open;
    }

    private UploadRuleVersion requireOwn(long enterpriseId, long versionId) {
        return versions.findOwn(enterpriseId, versionId)
                .orElseThrow(() -> new BizException(UploadRuleErrorCode.UPLOAD_RULE_VERSION_NOT_FOUND));
    }

    private VersionView view(UploadRuleVersion version, LocalDateTime now) {
        // 只有标着“生效中”的才可能已经被后一个版本取代而任务还没来得及标
        LocalDateTime supersededAt = version.status() != UploadRuleStatus.ACTIVE ? null
                : versions.nextAfter(version.enterpriseId(), version.dataType(), version.effectiveAt())
                        .map(UploadRuleVersion::effectiveAt).orElse(null);
        UploadRuleStatus status = version.statusAt(now, supersededAt);
        return new VersionView(version, status, version.cancellable(now),
                UploadRuleStateMachine.allowed(status, UploadRuleAction.ROLLBACK));
    }

    private static String summaryOf(UploadRuleVersion draft, UploadRuleConditions.Diff diff, boolean first) {
        String text;
        if (first) {
            text = "首次设置：" + UploadRuleConditions.describeAll(draft.conditions());
        } else if (draft.rollbackOfVersionNo() != null) {
            text = "回滚到 v" + draft.rollbackOfVersionNo() + "：" + UploadRuleConditions.describeDiff(diff);
        } else {
            text = UploadRuleConditions.describeDiff(diff);
        }
        return text.length() <= MAX_SUMMARY_LENGTH ? text : text.substring(0, MAX_SUMMARY_LENGTH - 1) + "…";
    }

    static AuditValues versionValues(UploadRuleVersion each) {
        AuditValues.Builder values = AuditValues.builder().put("数据类型", each.dataType())
                .put("状态", each.status()).put("条件数", each.conditions().size())
                .put("条件", UploadRuleConditions.describeAll(each.conditions()));
        if (each.versionNo() != null && each.status() != UploadRuleStatus.DRAFT) {
            values.put("版本号", each.versionNo());
        }
        if (each.effectiveAt() != null) {
            values.put("生效时间", each.effectiveAt());
        }
        if (each.rollbackOfVersionNo() != null) {
            values.put("回滚自版本", each.rollbackOfVersionNo());
        }
        return values.build();
    }

    private static List<UploadRuleCondition> conditionsOf(Optional<UploadRuleVersion> version) {
        return version.map(UploadRuleVersion::conditions).orElse(List.of());
    }

    private static void requireType(UploadRuleDataType dataType) {
        if (dataType == null) {
            throw new BizException(UploadRuleErrorCode.UPLOAD_RULE_REQUEST_INVALID);
        }
    }

    private static long enterpriseOf(CurrentUser user) {
        if (user.enterpriseId() == null) {
            throw new BizException(UploadRuleErrorCode.UPLOAD_RULE_REQUEST_INVALID);
        }
        return user.enterpriseId();
    }

    /** 记在版本上的姓名：账号上没有登记姓名时为 null；太长的截到列宽。 */
    private static String nameOf(CurrentUser user) {
        String name = trimmed(user.userName());
        return name == null || name.length() <= MAX_NAME_LENGTH ? name : name.substring(0, MAX_NAME_LENGTH);
    }

    /** 记在版本上的角色编码：有几个角色时按编码排好用逗号连起来，太长的截到列宽。 */
    private static String roleOf(CurrentUser user) {
        String roles = String.join(",", user.roles().stream().sorted().toList());
        if (roles.isEmpty()) {
            return null;
        }
        return roles.length() <= MAX_ROLE_LENGTH ? roles : roles.substring(0, MAX_ROLE_LENGTH);
    }

    private static String trimmed(String text) {
        if (text == null) {
            return null;
        }
        String stripped = text.strip();
        return stripped.isEmpty() ? null : stripped;
    }
}
