package com.sdp.masterdata.change;

import com.sdp.common.audit.AuditEvent;
import com.sdp.common.audit.AuditLogger;
import com.sdp.common.error.BizException;
import com.sdp.masterdata.category.CategoryChange;
import com.sdp.masterdata.category.CategoryChangeService;
import com.sdp.masterdata.category.CategoryDirectory;
import com.sdp.masterdata.category.CategoryDirectory.CategoryFacts;
import com.sdp.masterdata.category.ChangeContext;
import com.sdp.masterdata.dimension.DimensionChange;
import com.sdp.masterdata.dimension.DimensionChangeContext;
import com.sdp.masterdata.dimension.DimensionChangeLogEntry;
import com.sdp.masterdata.dimension.DimensionChangeService;
import com.sdp.masterdata.dimension.persistence.biz.JdbcDimensionChangeLogStore;
import com.sdp.masterdata.material.MaterialChange;
import com.sdp.masterdata.material.MaterialChangeContext;
import com.sdp.masterdata.material.MaterialChangeService;
import com.sdp.masterdata.mill.MillChange;
import com.sdp.masterdata.mill.MillChangeService;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import org.springframework.context.ApplicationEventPublisher;

/**
 * 正式的执行器：每个操作交给它所属模块的改动入口（校验、改数据、写那个模块的变更日志、留痕都是那边原有的）。
 *
 * <p>手里有两套改动入口，都是这里自己建的，不是应用里登记的那一套：
 * <ul>
 *   <li>正式的一套：留痕用真的审计组件；事件留到整张单的事务提交以后再发。</li>
 *   <li>试做的一套：不写留痕，事件随回滚丢掉。</li>
 * </ul>
 */
public final class ModuleChangeOpExecutor implements ChangeOpExecutor {

    private static final String TRIAL_REASON = "影响评估时的试做";

    /** 建一套改动入口：给什么审计组件、什么事件出口，就建出用它们的四个入口。 */
    public interface ServiceFactory {

        Services create(AuditLogger auditLogger, ApplicationEventPublisher events);
    }

    /** 四个模块的改动入口。 */
    public record Services(CategoryChangeService category, DimensionChangeService dimension,
                           MaterialChangeService material, MillChangeService mill) {
    }

    private final Services live;
    private final CapturingAuditLogger liveAudit;
    private final Services trial;
    private final CapturingAuditLogger trialAudit;
    private final CategoryDirectory categories;
    private final JdbcDimensionChangeLogStore dimensionLogs;
    private final ChangeJson json;

    public ModuleChangeOpExecutor(ServiceFactory factory, AuditLogger auditLogger, ApplicationEventPublisher events,
            CategoryDirectory categories, JdbcDimensionChangeLogStore dimensionLogs, ChangeJson json) {
        DeferredEventPublisher deferred = new DeferredEventPublisher(events);
        this.liveAudit = new CapturingAuditLogger(auditLogger);
        this.live = factory.create(liveAudit, deferred);
        this.trialAudit = new CapturingAuditLogger(null);
        this.trial = factory.create(trialAudit, deferred);
        this.categories = categories;
        this.dimensionLogs = dimensionLogs;
        this.json = json;
    }

    @Override
    public List<OpResult> execute(List<ChangeOp> ops, OpContext context, boolean trialRun) {
        Services services = trialRun ? trial : live;
        CapturingAuditLogger audit = trialRun ? trialAudit : liveAudit;
        String reason = context.reason() == null || context.reason().isBlank() ? TRIAL_REASON : context.reason();
        Function<String, Long> categoryIdByCode = code -> {
            CategoryFacts facts = categories.lookup(List.of(code)).get(code);
            return facts == null ? null : facts.categoryId();
        };
        List<OpResult> results = new ArrayList<>();
        audit.drain();
        try {
            for (int i = 0; i < ops.size(); i++) {
                ChangeOp op = ops.get(i);
                Object change = json.toChange(op, i, categoryIdByCode, context.effectiveDate());
                DimensionChangeLogEntry dimensionLog = null;
                try {
                    if (change instanceof CategoryChange c) {
                        services.category().apply(c, new ChangeContext(context.changeNo(), context.operatorId(),
                                context.operatorName(), reason, context.impact()));
                    } else if (change instanceof DimensionChange c) {
                        long logId = services.dimension().apply(c, new DimensionChangeContext(context.changeNo(),
                                context.operatorId(), context.operatorName(), reason, context.impact(),
                                context.reviewedAt())).logId();
                        dimensionLog = dimensionLogs.find(logId)
                                .orElseThrow(() -> new IllegalStateException("统计维度的变更日志没有写上"));
                    } else if (change instanceof MaterialChange c) {
                        services.material().apply(c, new MaterialChangeContext(context.changeNo(),
                                context.operatorId(), context.operatorName(), reason, context.impact()));
                    } else {
                        services.mill().apply((MillChange) change, new MaterialChangeContext(context.changeNo(),
                                context.operatorId(), context.operatorName(), reason, context.impact()));
                    }
                } catch (BizException e) {
                    throw new BizException(e.errorCode(),
                            "第 " + (i + 1) + " 个操作（" + op.kind().label() + "）：" + e.getMessage(), e);
                }
                results.add(resultOf(i, op, audit.drain(), dimensionLog));
            }
        } finally {
            audit.drain();
        }
        return results;
    }

    private OpResult resultOf(int index, ChangeOp op, List<AuditEvent> events, DimensionChangeLogEntry log) {
        AuditEvent event = events.isEmpty() ? null : events.get(0);
        HistoryTreatment history = HistoryRules.treatmentOf(op, log == null ? null : log.historyHandling());
        OpResult.Backfill backfill = null;
        if (history.inBackfillScope()) {
            String productName = log.productId() > 0
                    ? categories.product(log.productId()).map(info -> info.product().name()).orElse("")
                    : log.objectType().name().startsWith("DN") ? "公称口径与外径对照表适用的品名" : "";
            backfill = new OpResult.Backfill(log.logId(), log.changeType().name(), log.productId(), productName,
                    log.content(), log.targetCode());
        }
        return new OpResult(index, op.kind(), event == null ? op.kind().label() : event.summary(),
                event == null ? null : event.before().asMap(), event == null ? null : event.after().asMap(),
                history, backfill);
    }
}
