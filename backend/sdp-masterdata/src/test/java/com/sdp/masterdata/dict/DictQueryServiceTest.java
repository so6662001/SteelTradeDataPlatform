package com.sdp.masterdata.dict;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.error.BizException;
import com.sdp.common.error.ErrorCode;
import com.sdp.masterdata.change.DictType;
import com.sdp.masterdata.dict.DictItems.BandSchemeItem;
import com.sdp.masterdata.dict.DictItems.CategoryItem;
import java.time.Duration;
import java.util.List;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.transaction.support.TransactionOperations;

/**
 * 字典查询的入口：入参、版本比对、分段字典版本失效。出处是内存里的替身。
 */
class DictQueryServiceTest {

    private static final DictCaller CALLER = new DictCaller(9_625_001L, DictCaller.Env.PROD, "SRC-HQ");

    private final FakeDictSource source = FakeDictSource.sample();
    private final DictQueryService service = new DictQueryService(new DictCache(
            new DictAssembler(source, TransactionOperations.withoutTransaction()), DictSharedCache.NONE,
            new DictCache.Settings(Duration.ZERO, Duration.ZERO, Duration.ofMinutes(1), 1_000_000, Duration.ZERO,
                    "t:dict:")));

    @Test
    void US_D09_没带版本号_返回现行版本和全部条目_结构照原型() {
        source.versions.put(DictType.CATEGORY, "2026.11.02");

        DictResult result = service.query(CALLER, "category", null);

        assertThat(result.type()).isEqualTo("category");
        assertThat(result.version()).isEqualTo("2026.11.02");
        assertThat(result.changed()).isTrue();
        assertThat(result.items()).hasSize(3).first().isInstanceOf(CategoryItem.class);
    }

    @Test
    void MD_08_带的版本号和现行的一样_没有变化_不返回条目() {
        DictResult result = service.query(CALLER, "category", "2026.11.01");

        assertThat(result).isEqualTo(new DictResult("category", "2026.11.01", false, List.of()));
    }

    @Test
    void SQ_16_变更生效以后带旧版本号来查_拿到新版本的字典() {
        assertThat(service.query(CALLER, "material", "2026.11.01").changed()).isFalse();
        source.grades.add(new DictRows.GradeRow(20003, "Q355B", "低合金高强度结构钢", "GB/T 1591"));
        source.versions.put(DictType.MATERIAL, "2026.11.02");

        DictResult result = service.query(CALLER, "material", "2026.11.01");

        assertThat(result.changed()).isTrue();
        assertThat(result.version()).isEqualTo("2026.11.02");
        assertThat(result.items()).extracting("code").contains("Q355B");
        assertThat(service.query(CALLER, "material", "2026.11.02").changed()).isFalse();
    }

    @Test
    void 带的版本号平台没有过_就是不一样_返回全部() {
        DictResult result = service.query(CALLER, "units", "1999.01.01");

        assertThat(result.changed()).isTrue();
        assertThat(result.items()).isNotEmpty();
    }

    @ParameterizedTest
    @EnumSource(DictType.class)
    void 九种字典的编码都认_地址里的写法就是编码(DictType type) {
        DictResult result = service.query(CALLER, type.code(), null);

        assertThat(result.type()).isEqualTo(type.code());
        assertThat(result.items()).isNotEmpty();
        assertThat(result.items().get(0)).isInstanceOf(DictJson.itemType(type));
    }

    @Test
    void 原型列的九种类型都有() {
        // 原型“接口文档”页：type：category、material、mill、region、enum、dimension-templates、bands、units、
        // dimension-values（第九种是 2026-12-01 补上的，OQ-236 已确认九种都对 ERP 开放）
        for (String code : List.of("category", "material", "mill", "region", "enum", "dimension-templates", "bands",
                "units", "dimension-values")) {
            assertThat(service.query(CALLER, code, null).type()).isEqualTo(code);
        }
    }

    @Test
    void dicts_bands_就是查分段字典() {
        DictResult result = service.query(CALLER, "bands", null);

        assertThat(result.items()).isNotEmpty().allSatisfy(item -> assertThat(item).isInstanceOf(BandSchemeItem.class));
        assertThat(result.version()).isEqualTo(service.currentVersion(DictType.BANDS));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "categories", "CATEGORY", "Category", "band", "dimension_templates", "../enum",
            "category ", "warehouse"})
    void 不认识的字典类型按类型不对拒绝(String typeCode) {
        assertCode(() -> service.query(CALLER, typeCode, null), DictErrorCode.DICT_TYPE_INVALID);
    }

    @Test
    void 没有字典类型也按类型不对拒绝() {
        assertCode(() -> service.query(CALLER, (String) null, null), DictErrorCode.DICT_TYPE_INVALID);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "2026.11.01 or 1=1", "<script>", "2026.11.01\r\n"})
    void 版本号的写法不对_拒绝_不去查(String sinceVersion) {
        assertCode(() -> service.query(CALLER, "category", sinceVersion), DictErrorCode.DICT_VERSION_INVALID);
        assertThat(source.versionCalls.get()).isZero();
    }

    @Test
    void 调用方没有说清楚的不给查() {
        assertCode(() -> service.query(null, "category", null), DictErrorCode.DICT_CALLER_INVALID);
        assertCode(() -> new DictCaller(0, DictCaller.Env.PROD, "SRC"), DictErrorCode.DICT_CALLER_INVALID);
        assertCode(() -> new DictCaller(-1, DictCaller.Env.PROD, "SRC"), DictErrorCode.DICT_CALLER_INVALID);
        assertCode(() -> new DictCaller(9_625_001L, null, "SRC"), DictErrorCode.DICT_CALLER_INVALID);
        assertCode(() -> new DictCaller(9_625_001L, DictCaller.Env.SANDBOX, " "), DictErrorCode.DICT_CALLER_INVALID);
        assertCode(() -> new DictCaller(9_625_001L, DictCaller.Env.SANDBOX, "x".repeat(65)),
                DictErrorCode.DICT_CALLER_INVALID);
        assertThat(source.versionCalls.get()).isZero();
    }

    @Test
    void 字典是平台级的_换一家企业_换环境_不带来源系统_拿到的都一样() {
        DictResult first = service.query(CALLER, "mill", null);

        assertThat(service.query(new DictCaller(9_625_002L, DictCaller.Env.PROD, "SRC-B"), "mill", null))
                .isEqualTo(first);
        assertThat(service.query(new DictCaller(9_625_001L, DictCaller.Env.SANDBOX, null), "mill", null))
                .isEqualTo(first);
    }

    @Test
    void DQ_20_分段字典版本_和现行的一样才有效() {
        source.versions.put(DictType.BANDS, "2026.11.02");

        assertThat(service.checkBandVersion("2026.11.02")).isEqualTo(new BandVersionCheck(true, "2026.11.02"));
        assertThat(service.checkBandVersion("2026.11.01")).isEqualTo(new BandVersionCheck(false, "2026.11.02"));
        service.requireBandVersion("2026.11.02");
        assertCode(() -> service.requireBandVersion("2026.11.01"), DictErrorCode.BAND_VERSION_EXPIRED);
        assertCode(() -> service.requireBandVersion("2026.11.03"), DictErrorCode.BAND_VERSION_EXPIRED);
    }

    @Test
    void DQ_20_分段字典发了新版本_原来有效的版本就失效了_重新拉取以后有效() {
        String pulled = service.query(CALLER, "bands", null).version();
        service.requireBandVersion(pulled);

        source.versions.put(DictType.BANDS, "2026.12.01");

        assertCode(() -> service.requireBandVersion(pulled), DictErrorCode.BAND_VERSION_EXPIRED);
        // 原型对 3007 的处理办法：重新拉取 GET /dicts/bands 后重传
        String pulledAgain = service.query(CALLER, "bands", pulled).version();
        assertThat(pulledAgain).isEqualTo("2026.12.01");
        service.requireBandVersion(pulledAgain);
    }

    @Test
    void 别的字典的版本号不能当分段字典的版本号用() {
        source.versions.put(DictType.CATEGORY, "2026.11.09");
        source.versions.put(DictType.BANDS, "2026.11.02");

        assertCode(() -> service.requireBandVersion("2026.11.09"), DictErrorCode.BAND_VERSION_EXPIRED);
    }

    @Test
    void 分段字典版本号的写法不对_按写法不对拒绝_不算失效() {
        assertCode(() -> service.checkBandVersion(null), DictErrorCode.DICT_VERSION_INVALID);
        assertCode(() -> service.requireBandVersion(""), DictErrorCode.DICT_VERSION_INVALID);
        assertCode(() -> service.requireBandVersion("BD 2026"), DictErrorCode.DICT_VERSION_INVALID);
    }

    private static void assertCode(ThrowingCallable call, ErrorCode expected) {
        assertThatThrownBy(call).isInstanceOfSatisfying(BizException.class,
                e -> assertThat(e.errorCode()).isEqualTo(expected));
    }
}
