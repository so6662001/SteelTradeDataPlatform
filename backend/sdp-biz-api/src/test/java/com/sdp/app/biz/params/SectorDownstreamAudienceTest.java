package com.sdp.app.biz.params;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.enterprise.EnterpriseQueries;
import com.sdp.enterprise.status.DownstreamStatus;
import com.sdp.enterprise.status.SectorStatus;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.LongFunction;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

/** “全部下游企业”算哪些：有下游身份、不是已退出的；走一遍时一家不落、一家不重。 */
class SectorDownstreamAudienceTest {

    private static final LocalDateTime AT = LocalDateTime.of(2026, 11, 23, 10, 0);

    private final List<Integer> walkSizes = new ArrayList<>();

    /** 企业标识从 1 到 count，状态由 statusOf 定。取数的一方和正式的一样：标识从大到小、比 beforeId 小的一批。 */
    private SectorDownstreamAudience audience(int count, LongFunction<SectorStatus> statusOf) {
        EnterpriseQueries queries = new EnterpriseQueries(null, null) {

            @Override
            public List<DownstreamStatus> downstreamStatusesBefore(long beforeId, int limit) {
                walkSizes.add(limit);
                List<DownstreamStatus> page = new ArrayList<>();
                for (long id = Math.min(count, beforeId - 1); id >= 1 && page.size() < limit; id--) {
                    page.add(new DownstreamStatus(id, statusOf.apply(id), 1, AT, null, null, null));
                }
                return page;
            }
        };
        return new SectorDownstreamAudience(new ObjectProvider<>() {

            @Override
            public EnterpriseQueries getObject() {
                return queries;
            }
        });
    }

    private static List<Long> collect(SectorDownstreamAudience audience, int batchSize, List<Integer> batchSizes) {
        List<Long> seen = new ArrayList<>();
        audience.forEachBatch(batchSize, batch -> {
            batchSizes.add(batch.size());
            seen.addAll(batch);
        });
        return seen;
    }

    @Test
    void 入驻中_正常_已暂停_退出冷静期的都通知_已退出的不通知() {
        SectorStatus[] statuses = SectorStatus.values();
        SectorDownstreamAudience audience = audience(10, id -> statuses[(int) (id % statuses.length)]);

        List<Long> seen = collect(audience, 500, new ArrayList<>());

        List<Long> expected = new ArrayList<>();
        for (long id = 10; id >= 1; id--) {
            if (statuses[(int) (id % statuses.length)] != SectorStatus.EXITED) {
                expected.add(id);
            }
        }
        assertThat(seen).containsExactlyElementsOf(expected);
        assertThat(expected).hasSize(8);
    }

    @Test
    void 企业多的时候一批一批走_每批不超过要的数_一家不落一家不重() {
        List<Integer> batchSizes = new ArrayList<>();
        List<Long> seen = collect(audience(1234, id -> SectorStatus.NORMAL), 500, batchSizes);

        assertThat(batchSizes).containsExactly(500, 500, 234);
        assertThat(seen).hasSize(1234).doesNotHaveDuplicates();
        assertThat(seen).isSortedAccordingTo(Comparator.reverseOrder());
    }

    @Test
    void 正好是整批的倍数_多取一批发现没有了才停_不多给一批空的() {
        List<Integer> batchSizes = new ArrayList<>();
        List<Long> seen = collect(audience(1000, id -> SectorStatus.NORMAL), 500, batchSizes);

        assertThat(batchSizes).containsExactly(500, 500);
        assertThat(seen).hasSize(1000);
        assertThat(walkSizes).hasSize(3);
    }

    @Test
    void 中间一整批都是已退出的_不会就此停下_后面的照样通知() {
        // 标识 501 到 1000 的全部已退出：第一批取回来筛完是空的
        List<Integer> batchSizes = new ArrayList<>();
        List<Long> seen = collect(audience(1200, id -> id > 500 && id <= 1000 ? SectorStatus.EXITED
                : SectorStatus.NORMAL), 500, batchSizes);

        assertThat(seen).hasSize(700).doesNotHaveDuplicates();
        assertThat(seen).contains(1200L, 1001L, 500L, 1L).doesNotContain(1000L, 501L);
        assertThat(batchSizes).doesNotContain(0);
    }

    @Test
    void 要的一批比企业模块一次给的上限大_按上限取() {
        collect(audience(10, id -> SectorStatus.NORMAL), 5000, new ArrayList<>());

        assertThat(walkSizes).containsOnly(EnterpriseQueries.MAX_WALK_BATCH);
    }

    @Test
    void 一家下游企业都没有_什么也不给() {
        List<Integer> batchSizes = new ArrayList<>();

        assertThat(collect(audience(0, id -> SectorStatus.NORMAL), 500, batchSizes)).isEmpty();
        assertThat(batchSizes).isEmpty();
    }
}
