package com.sdp.enterprise.qualification;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditEvent;
import com.sdp.common.audit.AuditLogger;
import com.sdp.common.audit.AuditValues;
import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.Permissions;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.id.IdGenerator;
import com.sdp.enterprise.EnterpriseTime;
import com.sdp.enterprise.qualification.persistence.biz.JdbcMaterialItemStore;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import org.springframework.transaction.support.TransactionOperations;

/**
 * 证明材料清单的配置（OP-25，原型“材料清单配置”）：看、增加、编辑（含启用停用）。不删除，停用的不再要求。
 *
 * <p>停用或改动以后，新提交的申请按新的清单要求；已经提交的申请不受影响。每次改动留痕。
 * 清单里钢材各大类、非钢材各大类至少各留一项启用的：SM-01 要求每个申报的大类都有证明材料，一项都没有厂家就交不了。
 */
public class QualificationChecklistService {

    static final int MAX_NAME_LENGTH = 100;
    static final int MAX_CHECK_POINT_LENGTH = 300;
    static final int MAX_GROUP_LENGTH = 60;
    private static final int SORT_STEP = 10;

    private final JdbcMaterialItemStore items;
    private final IdGenerator ids;
    private final AuditLogger auditLogger;
    private final TransactionOperations bizTransaction;
    private final Clock clock;

    public QualificationChecklistService(JdbcMaterialItemStore items, IdGenerator ids, AuditLogger auditLogger,
            TransactionOperations bizTransaction, Clock clock) {
        this.items = items;
        this.ids = ids;
        this.auditLogger = auditLogger;
        this.bizTransaction = bizTransaction;
        this.clock = clock;
    }

    /** 清单的全部项（停用的也在），按显示顺序。 */
    public List<MaterialItem> list() {
        Permissions.require(Feature.OP_QUALIFICATION_REVIEW, AccessLevel.READ);
        return items.all();
    }

    /**
     * 增加一项。
     *
     * @throws BizException 3768 内容不合要求，或者清单已经满了
     */
    public MaterialItem add(MaterialItemDraft draft) {
        CurrentUser operator = Permissions.require(Feature.OP_QUALIFICATION_REVIEW, AccessLevel.OPERATE);
        List<MaterialItem> all = items.all();
        if (all.size() >= JdbcMaterialItemStore.MAX_ITEMS) {
            throw new BizException(QualificationErrorCode.QUALIFICATION_MATERIAL_ITEM_INVALID,
                    "材料清单最多 " + JdbcMaterialItemStore.MAX_ITEMS + " 项");
        }
        int sortNo = draft.sortNo() != null ? draft.sortNo()
                : all.stream().mapToInt(MaterialItem::sortNo).max().orElse(0) + SORT_STEP;
        MaterialItem created = checked(ids.nextId(), draft, sortNo, 1, true);
        AuditEvent event = AuditEvent.of(AuditAction.QUALIFICATION_CHECKLIST_CHANGE)
                .object(QualificationSupport.OBJECT_MATERIAL_ITEM, created.itemId())
                .summary("厂家资格的材料清单：增加一项").after(values(created)).build();
        auditLogger.run(event, op -> bizTransaction.executeWithoutResult(
                tx -> items.insert(created, operator.userId(), EnterpriseTime.now(clock))));
        return items.find(created.itemId()).orElse(created);
    }

    /**
     * 编辑一项（改内容、启用、停用）。
     *
     * @param rowVersion 读到这一项时的行版本号
     * @throws BizException 3101 没有这一项；3768 内容不合要求，或者改完以后钢材各大类、非钢材各大类一项启用的都没有了；
     *                      3769 这一项刚被别人改过
     */
    public MaterialItem update(long itemId, MaterialItemDraft draft, int rowVersion) {
        CurrentUser operator = Permissions.require(Feature.OP_QUALIFICATION_REVIEW, AccessLevel.OPERATE);
        MaterialItem before = items.find(itemId)
                .orElseThrow(() -> new BizException(CommonErrorCode.RESOURCE_NOT_FOUND, "材料清单里没有这一项"));
        MaterialItem next = checked(itemId, draft, draft.sortNo() != null ? draft.sortNo() : before.sortNo(),
                rowVersion + 1, before.enabled());
        List<MaterialItem> others = new ArrayList<>(items.all());
        others.removeIf(item -> item.itemId() == itemId);
        requireEachKindCovered(others, next);
        AuditEvent event = AuditEvent.of(AuditAction.QUALIFICATION_CHECKLIST_CHANGE)
                .object(QualificationSupport.OBJECT_MATERIAL_ITEM, itemId)
                .summary("厂家资格的材料清单：" + (before.enabled() == next.enabled() ? "编辑一项"
                        : next.enabled() ? "启用一项" : "停用一项"))
                .before(values(before)).after(values(next)).build();
        auditLogger.run(event, op -> bizTransaction.executeWithoutResult(tx -> {
            if (!items.update(next, rowVersion, operator.userId(), EnterpriseTime.now(clock))) {
                throw new BizException(QualificationErrorCode.QUALIFICATION_MATERIAL_ITEM_CONFLICT);
            }
        }));
        return items.find(itemId).orElse(next);
    }

    private static MaterialItem checked(long itemId, MaterialItemDraft draft, int sortNo, int rowVersion,
            boolean enabledByDefault) {
        String name = trim(draft.name());
        String checkPoint = trim(draft.checkPoint());
        String group = trim(draft.groupName());
        boolean anyOf = draft.requirement() == MaterialRequirement.ANY_OF_GROUP;
        if (draft.scope() == null || draft.requirement() == null || name.isEmpty() || name.length() > MAX_NAME_LENGTH
                || checkPoint.length() > MAX_CHECK_POINT_LENGTH || group.length() > MAX_GROUP_LENGTH
                || (anyOf && group.isEmpty()) || sortNo < 0) {
            throw new BizException(QualificationErrorCode.QUALIFICATION_MATERIAL_ITEM_INVALID);
        }
        return new MaterialItem(itemId, draft.scope(), name, checkPoint, draft.requirement(), anyOf ? group : null,
                draft.enabled() == null ? enabledByDefault : draft.enabled(), sortNo, rowVersion);
    }

    private static void requireEachKindCovered(List<MaterialItem> others, MaterialItem changed) {
        List<MaterialItem> all = new ArrayList<>(others);
        all.add(changed);
        for (MaterialScope scope : List.of(MaterialScope.STEEL_EACH, MaterialScope.NON_STEEL_EACH)) {
            if (all.stream().noneMatch(item -> item.enabled() && item.scope() == scope)) {
                throw new BizException(QualificationErrorCode.QUALIFICATION_MATERIAL_ITEM_INVALID,
                        "“" + scope.label() + "”至少要留一项启用的材料：每个申报的大类都要有证明材料");
            }
        }
    }

    private static String trim(String text) {
        return text == null ? "" : text.trim();
    }

    private static AuditValues values(MaterialItem item) {
        AuditValues.Builder values = AuditValues.builder().put("适用品类", item.scope()).put("材料名称", item.name())
                .put("要求", item.requirement()).put("启用", item.enabled()).put("顺序", item.sortNo());
        if (item.groupName() != null) {
            values.put("同组", item.groupName());
        }
        return values.build();
    }
}
