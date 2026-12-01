package com.sdp.masterdata.change;

import com.sdp.common.error.BizException;
import com.sdp.common.id.IdGenerator;
import com.sdp.common.paging.KeysetPage;
import com.sdp.common.params.ParamReader;
import com.sdp.common.params.PlatformParams;
import com.sdp.masterdata.change.MasterChangeImpact.BackfillPreview;
import com.sdp.masterdata.change.persistence.biz.JdbcNormBackfillStore;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import org.springframework.dao.DuplicateKeyException;

/**
 * 归一回补批次（V0.13，MD-42、PV-134）：规格归一类变更复核通过后不立即回补历史，生成待回补项，
 * 挂到下一个回补生效日的批次上；页面可以查批次、待回补项和执行结果。
 *
 * <p>这里没有、也不要加“提前回补”“单项强制回补”的入口（MD-42）。批次的执行在 T-M4-10：它按
 * {@link NormBackfillItem#dimLogId()} 找到统计维度变更日志里的那一条，逐个历史格子判定，把结果写回来。
 */
public class NormBackfillService {

    /** 找“还没开始执行的批次”时最多往后看几个周期。 */
    private static final int MAX_LOOKAHEAD = 24;

    private final JdbcNormBackfillStore store;
    private final Supplier<ParamReader> params;
    private final IdGenerator idGenerator;
    private final ChangeClock clock;

    public NormBackfillService(JdbcNormBackfillStore store, Supplier<ParamReader> params, IdGenerator idGenerator,
            ChangeClock clock) {
        this.store = store;
        this.params = params;
        this.idGenerator = idGenerator;
        this.clock = clock;
    }

    /**
     * 页面最上面的一栏。
     *
     * @param nextEffectiveDate 下一个回补生效日
     * @param frequency         回补生效周期：TEN_DAY、MONTHLY、QUARTERLY
     * @param minBackfillBatch  最小回补批量（家）
     * @param k                 单元格最小贡献企业数（家）
     * @param batch             下一个回补生效日的批次；还没有待回补项时没有批次
     * @param itemCount         这个批次现在有多少待回补项
     */
    public record Overview(LocalDate nextEffectiveDate, String frequency, int minBackfillBatch, int k,
                           Optional<NormBackfillBatch> batch, int itemCount) {
    }

    public Overview overview() {
        var snapshot = params.get().snapshot();
        String frequency = snapshot.choice(PlatformParams.DISCLOSURE_BACKFILL_FREQUENCY);
        LocalDate next = BackfillCalendar.next(frequency, clock.today());
        Optional<NormBackfillBatch> batch = store.findBatchByDate(next);
        return new Overview(next, frequency, snapshot.intValue(PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH),
                snapshot.intValue(PlatformParams.DISCLOSURE_K), batch,
                batch.map(found -> store.countItems(found.batchId())).orElse(0));
    }

    /** 批次，回补生效日从新到旧。 */
    public KeysetPage<NormBackfillBatch> batches(String cursor, int pageSize) {
        return store.pageBatches(cursor, pageSize);
    }

    public NormBackfillBatch batch(long batchId) {
        return store.findBatch(batchId)
                .orElseThrow(() -> new BizException(MasterChangeErrorCode.BACKFILL_BATCH_NOT_FOUND));
    }

    /** 一个批次的待回补项和它们的执行结果，按生成的先后。 */
    public KeysetPage<NormBackfillItem> items(long batchId, String cursor, int pageSize) {
        batch(batchId);
        return store.pageItems(batchId, cursor, pageSize);
    }

    public int itemCount(long batchId) {
        return store.countItems(batchId);
    }

    /** 一张变更单生成的待回补项。 */
    public List<NormBackfillItem> itemsOfChange(long changeId) {
        return store.itemsOfChange(changeId);
    }

    /**
     * 变更复核通过了：给它在回补范围内的操作各生成一条待回补项，挂到批次上。要在复核的那个事务里调用。
     *
     * @param change   复核通过以后的变更单
     * @param previews 试做得出的、在回补范围内的操作
     * @return 挂到了哪个批次；没有在范围内的操作时为空
     */
    public Optional<NormBackfillBatch> attach(MasterChange change, List<BackfillPreview> previews) {
        if (previews.isEmpty()) {
            return Optional.empty();
        }
        LocalDateTime now = clock.now();
        String frequency = params.get().snapshot().choice(PlatformParams.DISCLOSURE_BACKFILL_FREQUENCY);
        NormBackfillBatch batch = pendingBatch(frequency,
                BackfillCalendar.forChange(frequency, now.toLocalDate(), change.effectiveDate()), now);
        for (BackfillPreview preview : previews) {
            store.insertItem(new NormBackfillItem(idGenerator.nextId(), batch.batchId(), change.changeId(),
                    change.changeNo(), preview.opIndex(), preview.changeType(), preview.productId(),
                    preview.productName(), preview.changeText(), preview.targetSpec(), change.submitterId(),
                    change.submitterName(), change.reviewerId(), change.reviewerName(), change.reviewedAt(),
                    change.effectiveDate(), null, null, null, null, null, null), now);
        }
        return Optional.of(batch);
    }

    /** 变更生效了：把统计维度变更日志的标识补到它的待回补项上。要在生效的那个事务里调用。 */
    public void bindLogs(long changeId, List<OpResult> results) {
        LocalDateTime now = clock.now();
        for (OpResult result : results) {
            if (result.backfill() != null) {
                store.bindLog(changeId, result.index(), result.backfill().dimLogId(), now);
            }
        }
    }

    /** 从这个回补生效日起，找第一个还没开始执行的批次；没有就建一个。 */
    private NormBackfillBatch pendingBatch(String frequency, LocalDate date, LocalDateTime now) {
        LocalDate candidate = date;
        for (int i = 0; i < MAX_LOOKAHEAD; i++) {
            Optional<NormBackfillBatch> existing = store.findBatchByDate(candidate);
            if (existing.isEmpty()) {
                try {
                    store.insertBatch(idGenerator.nextId(), candidate, now);
                } catch (DuplicateKeyException e) {
                    // 别的复核同时建了这一天的批次：用它的
                }
                existing = store.findBatchByDate(candidate);
            }
            if (existing.isPresent() && existing.get().status() == NormBackfillBatchStatus.PENDING) {
                return existing.get();
            }
            // 这一天的批次已经在执行或者执行完了：挂到下一个周期
            candidate = BackfillCalendar.next(frequency, candidate);
        }
        throw new IllegalStateException("找不到还没开始执行的回补批次");
    }
}
