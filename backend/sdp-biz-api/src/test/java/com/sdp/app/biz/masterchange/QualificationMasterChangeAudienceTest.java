package com.sdp.app.biz.masterchange;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.enterprise.listing.CategoryDeclaration;
import com.sdp.enterprise.qualification.MillQualification;
import com.sdp.enterprise.qualification.QualificationStatus;
import com.sdp.enterprise.qualification.QualifiedCategory;
import com.sdp.masterdata.change.MasterChangeAudience.QualifiedMill;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * 主数据变更问“哪些厂家有某些大类的资格、哪些下游申报了某些大类”的适配器：把已通过的资格走一遍、逐家问有效的资格大类；
 * 把下游企业一批一批走一遍、按画像看申报的大类。这里不连库，企业模块那几个入口用假的。
 */
class QualificationMasterChangeAudienceTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 30, 10, 0);

    private final List<MillQualification> approved = new ArrayList<>();
    private final Map<Long, List<QualifiedCategory>> own = new LinkedHashMap<>();
    private final List<Long> downstream = new ArrayList<>();
    private final Map<Long, List<String>> declared = new LinkedHashMap<>();
    private final List<Integer> pageSizes = new ArrayList<>();
    private final List<Integer> declaredBatches = new ArrayList<>();

    private final QualificationMasterChangeAudience audience = new QualificationMasterChangeAudience(
            (before, limit) -> {
                pageSizes.add(limit);
                return approved.stream().filter(q -> q.qualificationId() < before)
                        .sorted((a, b) -> Long.compare(b.qualificationId(), a.qualificationId())).limit(limit).toList();
            },
            enterpriseId -> own.getOrDefault(enterpriseId, List.of()),
            (batchSize, consumer) -> {
                for (int from = 0; from < downstream.size(); from += batchSize) {
                    consumer.accept(downstream.subList(from, Math.min(downstream.size(), from + batchSize)));
                }
            },
            (ids, at) -> {
                assertThat(at).isEqualTo(NOW);
                declaredBatches.add(ids.size());
                return declaredOf(ids);
            }, 3, () -> NOW);

    private Map<Long, List<CategoryDeclaration>> declaredOf(Collection<Long> ids) {
        Map<Long, List<CategoryDeclaration>> result = new LinkedHashMap<>();
        for (Long id : ids) {
            if (declared.containsKey(id)) {
                result.put(id, declared.get(id).stream()
                        .map(code -> new CategoryDeclaration(id, code, 1, false, NOW.minusDays(1), null)).toList());
            }
        }
        return result;
    }

    private void mill(long qualificationId, long enterpriseId, String name, QualifiedCategory... categories) {
        approved.add(new MillQualification(qualificationId, enterpriseId, name, QualificationStatus.APPROVED, 1, true,
                false, LocalDate.of(2026, 1, 1), LocalDate.of(2027, 1, 1), null, null, List.of(), 1L, null, null,
                NOW, NOW));
        own.put(enterpriseId, List.of(categories));
    }

    private static QualifiedCategory category(String code, Long... productIds) {
        return new QualifiedCategory(code, true, List.of(productIds), LocalDate.of(2027, 1, 1), List.of());
    }

    @Test
    void 只列出对这些大类有有效资格的厂家_带上它全部资格大类里登记的自产品名() {
        mill(11, 9_605_301L, "甲厂", category("PIPE", 13L, 14L), category("SECTION"));
        mill(12, 9_605_302L, "乙厂", category("SECTION", 21L));
        mill(13, 9_605_303L, "丙厂", category("PLATE", 31L));
        // 资格标着已通过，但有效的资格大类是空的（过了有效期）：不算
        mill(14, 9_605_304L, "丁厂");

        List<QualifiedMill> mills = audience.millsQualifiedFor(List.of("PIPE", "SECTION"));

        assertThat(mills).extracting(QualifiedMill::name).containsExactly("甲厂", "乙厂");
        assertThat(mills.get(0).ownProductsByCategory()).containsOnly(Map.entry("PIPE", Set.of(13L, 14L)),
                Map.entry("SECTION", Set.of()));
        assertThat(mills.get(1).ownProductsByCategory()).containsOnly(Map.entry("SECTION", Set.of(21L)));
        assertThat(audience.millsQualifiedFor(List.of("NOPE"))).isEmpty();
        pageSizes.clear();
        assertThat(audience.millsQualifiedFor(List.of())).isEmpty();
        assertThat(pageSizes).as("没有要问的大类就不去走").isEmpty();
    }

    @Test
    void 已通过的资格多于一页时接着往下走_一家不落() {
        int count = QualificationMasterChangeAudience.PAGE * 2 + 7;
        for (int i = 1; i <= count; i++) {
            mill(i, 9_606_000L + i, "厂" + i, category(i % 2 == 0 ? "PIPE" : "PLATE", (long) i));
        }
        List<QualifiedMill> mills = audience.millsQualifiedFor(List.of("PIPE"));
        assertThat(mills).hasSize(count / 2);
        assertThat(mills).extracting(QualifiedMill::enterpriseId).isSorted().doesNotHaveDuplicates();
        assertThat(pageSizes).hasSize(3).containsOnly(QualificationMasterChangeAudience.PAGE);
    }

    @Test
    void 下游只给现在申报了这些大类的_一批不超过申报查询的上限() {
        for (long id = 9_605_401L; id <= 9_605_408L; id++) {
            downstream.add(id);
        }
        declared.put(9_605_401L, List.of("PIPE"));
        declared.put(9_605_402L, List.of("PLATE"));
        declared.put(9_605_405L, List.of("PLATE", "SECTION"));
        // 9605403 没有上架过，不在申报查询的结果里

        List<List<Long>> batches = new ArrayList<>();
        audience.forEachDownstreamDeclaring(List.of("PIPE", "SECTION"), 500, batches::add);

        assertThat(batches).containsExactly(List.of(9_605_401L), List.of(9_605_405L));
        assertThat(declaredBatches).containsExactly(3, 3, 2);

        batches.clear();
        audience.forEachDownstreamDeclaring(List.of(), 500, batches::add);
        audience.forEachDownstreamDeclaring(List.of("NOPE"), 2, batches::add);
        assertThat(batches).isEmpty();
    }
}
