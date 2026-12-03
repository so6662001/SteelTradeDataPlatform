package com.sdp.enterprise.qualification;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.enterprise.qualification.QualificationOpsViews.GrantedBuyers;
import com.sdp.enterprise.qualification.QualificationOpsViews.RejectReason;
import com.sdp.enterprise.qualification.QualificationStatistics.BuyerMerge;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * T-M1-23 补的两条统计规则，不连库：“驳回的主要原因”怎么定、“已取得资格的厂家”怎么按购买主体归并。
 */
class QualificationStatisticsTest {

    // ---------------------------------------------------------------- 驳回的主要原因

    @Test
    void 主要原因_是被判为不满足次数最多的那一项_带次数() {
        List<RejectReason> main = QualificationStatistics.mainRejectReasons(counts(
                ReviewCheck.CAPACITY, 2, ReviewCheck.BRAND_OWNED, 5, ReviewCheck.AFFILIATES_CHECKED, 1));

        assertThat(main).containsExactly(new RejectReason(ReviewCheck.BRAND_OWNED, 5));
    }

    @Test
    void 主要原因_并列最多的都列出来_按四项审核内容固定的先后_不看放进去的先后() {
        Map<ReviewCheck, Long> counts = new EnumMap<>(ReviewCheck.class);
        counts.put(ReviewCheck.AFFILIATES_CHECKED, 3L);
        counts.put(ReviewCheck.IN_SCOPE, 1L);
        counts.put(ReviewCheck.CAPACITY, 3L);
        counts.put(ReviewCheck.BRAND_OWNED, 3L);

        assertThat(QualificationStatistics.mainRejectReasons(counts)).containsExactly(
                new RejectReason(ReviewCheck.CAPACITY, 3), new RejectReason(ReviewCheck.BRAND_OWNED, 3),
                new RejectReason(ReviewCheck.AFFILIATES_CHECKED, 3));
    }

    @Test
    void 主要原因_四项都并列时四项都列() {
        assertThat(QualificationStatistics.mainRejectReasons(counts(ReviewCheck.CAPACITY, 1, ReviewCheck.IN_SCOPE, 1,
                ReviewCheck.BRAND_OWNED, 1, ReviewCheck.AFFILIATES_CHECKED, 1)))
                .extracting(RejectReason::check).containsExactly(ReviewCheck.values());
    }

    @Test
    void 主要原因_一项不满足的都没有记_没有主要原因_次数是零的不算() {
        assertThat(QualificationStatistics.mainRejectReasons(Map.of())).isEmpty();
        assertThat(QualificationStatistics.mainRejectReasons(counts(ReviewCheck.CAPACITY, 0))).isEmpty();
    }

    @Test
    void 主要原因_给人看的说法是原型里这一项的叫法加上不满足时的答案() {
        assertThat(new RejectReason(ReviewCheck.CAPACITY, 1).label()).isEqualTo("是否有自己的生产能力：否");
        assertThat(new RejectReason(ReviewCheck.IN_SCOPE, 1).label()).isEqualTo("资格品类是否在受理范围内：不在");
        assertThat(new RejectReason(ReviewCheck.BRAND_OWNED, 1).label()).isEqualTo("品牌是否归其所有：否");
        assertThat(new RejectReason(ReviewCheck.AFFILIATES_CHECKED, 1).label()).isEqualTo("集团关联企业是否已核对：有疑问");
    }

    // ---------------------------------------------------------------- 按购买主体归并

    @Test
    void 归并_没有集团归并时和企业数一样() {
        BuyerMerge merge = new BuyerMerge();
        merge.add(granted(1, true, false), 1);
        merge.add(granted(2, false, true), 2);
        merge.add(granted(3, true, true), 3);
        merge.add(granted(4, true, false), 4);

        assertThat(merge.result(false)).isEqualTo(new GrantedBuyers(4, 2, 1, 1, false));
    }

    @Test
    void 归并_同一个购买主体下的几家算一个_钢材非钢材取并集() {
        BuyerMerge merge = new BuyerMerge();
        // 本部 10 只有钢材，关联企业 11 只有非钢材、12 只有钢材：合起来是一个，两类都有
        merge.add(granted(10, true, false), 10);
        merge.add(granted(11, false, true), 10);
        merge.add(granted(12, true, false), 10);
        // 本部 20 自己没有资格，两家关联企业都只有非钢材：合起来是一个，只有非钢材
        merge.add(granted(21, false, true), 20);
        merge.add(granted(22, false, true), 20);
        merge.add(granted(30, true, false), 30);

        GrantedBuyers buyers = merge.result(false);
        assertThat(buyers).isEqualTo(new GrantedBuyers(3, 1, 1, 1, false));
        assertThat(buyers.total()).isEqualTo(buyers.steelOnly() + buyers.nonSteelOnly() + buyers.both());
    }

    @Test
    void 归并_两类都没有的不算_和按企业数的口径一样_没数完的带着标记() {
        BuyerMerge merge = new BuyerMerge();
        merge.add(granted(1, false, false), 1);
        merge.add(granted(2, true, false), 2);
        // 同一个购买主体里一家两类都没有、一家有钢材：算一个只有钢材的
        merge.add(granted(3, false, false), 4);
        merge.add(granted(4, true, false), 4);

        assertThat(merge.result(true)).isEqualTo(new GrantedBuyers(2, 2, 0, 0, true));
        assertThat(new BuyerMerge().result(false)).isEqualTo(new GrantedBuyers(0, 0, 0, 0, false));
    }

    // ---------------------------------------------------------------- 小工具

    private static Map<ReviewCheck, Long> counts(Object... pairs) {
        Map<ReviewCheck, Long> counts = new EnumMap<>(ReviewCheck.class);
        for (int i = 0; i < pairs.length; i += 2) {
            counts.put((ReviewCheck) pairs[i], ((Number) pairs[i + 1]).longValue());
        }
        return counts;
    }

    private static MillQualification granted(long enterpriseId, boolean steel, boolean nonSteel) {
        return new MillQualification(enterpriseId + 1000, enterpriseId, "企业" + enterpriseId,
                QualificationStatus.APPROVED, 3, steel, nonSteel, LocalDate.of(2026, 1, 1), LocalDate.of(2027, 1, 1),
                null, null, List.of(), enterpriseId + 2000, null, null, LocalDateTime.of(2026, 1, 1, 10, 0),
                LocalDateTime.of(2026, 1, 1, 9, 0));
    }
}
