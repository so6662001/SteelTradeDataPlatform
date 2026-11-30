package com.sdp.app.biz.qualification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.sdp.app.biz.qualification.QualificationBrandLinker.Finding;
import com.sdp.app.biz.qualification.QualificationBrandLinker.LinkState;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.context.PortalSide;
import com.sdp.common.context.RequestContext;
import com.sdp.common.error.BizException;
import com.sdp.enterprise.qualification.ApplicationBrand;
import com.sdp.enterprise.qualification.BrandProofType;
import com.sdp.enterprise.qualification.QualificationApproved;
import com.sdp.enterprise.qualification.QualificationApproved.ApprovedBrand;
import com.sdp.enterprise.qualification.QualificationScopeQueries;
import com.sdp.enterprise.qualification.QualifiedCategory;
import com.sdp.masterdata.category.CategoryDirectory;
import com.sdp.masterdata.category.CategoryDirectory.CategoryFacts;
import com.sdp.masterdata.material.MaterialChangeContext;
import com.sdp.masterdata.material.MaterialErrorCode;
import com.sdp.masterdata.material.MaterialStatus;
import com.sdp.masterdata.mill.Brand;
import com.sdp.masterdata.mill.BrandDictionary;
import com.sdp.masterdata.mill.BrandMatch;
import com.sdp.masterdata.mill.BrandView;
import com.sdp.masterdata.mill.MillChange.LinkBrand;
import com.sdp.masterdata.mill.MillChangeService;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;

/**
 * 资格登记的品牌在品牌字典那边是什么情况、复核通过时关联不关联。品牌字典、品类树、资格的查询都用替身。
 */
class QualificationBrandLinkerTest {

    private static final long MILL = 9_600_601L;
    private static final long OTHER = 9_600_602L;
    private static final String STEEL = "CONSTRUCTION_STEEL";
    private static final String COIL = "HOT_ROLLED_COIL";
    private static final String PIPE = "PIPE";

    private final BrandDictionary dictionary = mock(BrandDictionary.class);
    private final CategoryDirectory categories = mock(CategoryDirectory.class);
    private final QualificationScopeQueries scope = mock(QualificationScopeQueries.class);
    private final MillChangeService changes = mock(MillChangeService.class);
    /** 字典里的词：大类 → 词 → 品牌标识。 */
    private final Map<String, Map<String, Long>> words = new LinkedHashMap<>();
    private final Map<Long, Brand> brands = new LinkedHashMap<>();
    private QualificationBrandLinker linker;

    @BeforeEach
    void wire() {
        when(categories.categories()).thenReturn(List.of(facts(STEEL), facts(COIL), facts(PIPE)));
        when(dictionary.resolveAll(any(), anyCollection())).thenAnswer(call -> {
            Map<String, BrandMatch> found = new LinkedHashMap<>();
            Map<String, Long> inCategory = words.getOrDefault(call.<String>getArgument(0), Map.of());
            for (String reported : call.<java.util.Collection<String>>getArgument(1)) {
                Long brandId = inCategory.get(reported);
                if (brandId != null && brands.get(brandId).enabled()) {
                    found.put(reported, new BrandMatch(brandId, brands.get(brandId).name(), 1L, "某厂", false));
                }
            }
            return found;
        });
        when(dictionary.find(any(Long.class))).thenAnswer(call -> Optional.ofNullable(
                brands.get(call.<Long>getArgument(0))).map(brand -> new BrandView(brand, null, List.of(), List.of())));
        qualified(STEEL);
        linker = new QualificationBrandLinker(provider(dictionary), provider(categories), provider(scope),
                provider(changes));
        RequestContext.setCurrentUser(new CurrentUser(9_100_036L, null, PortalSide.PLATFORM, Set.of("OP_SUPER"),
                "op_super", "复核的人"));
    }

    @AfterEach
    void logout() {
        RequestContext.clear();
    }

    @SuppressWarnings("unchecked")
    private static <T> ObjectProvider<T> provider(T bean) {
        ObjectProvider<T> provider = mock(ObjectProvider.class);
        when(provider.getObject()).thenReturn(bean);
        when(provider.getIfAvailable()).thenReturn(bean);
        return provider;
    }

    private static CategoryFacts facts(String code) {
        return new CategoryFacts(1L, code, code, true, true, true, null);
    }

    private void qualified(String... codes) {
        when(scope.ownCategoriesOf(MILL)).thenReturn(java.util.Arrays.stream(codes).map(code ->
                new QualifiedCategory(code, true, List.of(), LocalDate.now().plusYears(1), List.of(MILL))).toList());
    }

    /** 字典里的一个品牌：在这些大类里按名称归得到。 */
    private void brand(long brandId, String name, Long owner, MaterialStatus status, String... codes) {
        brands.put(brandId, new Brand(brandId, 1L, name, false, owner, owner == null ? null : "依据", null, status, 3));
        for (String code : codes) {
            words.computeIfAbsent(code, key -> new LinkedHashMap<>()).put(name, brandId);
        }
    }

    private static QualificationApproved approved(String... brandNames) {
        return new QualificationApproved(1L, MILL, 2L, "QA-0001", false, List.of(STEEL),
                java.util.Arrays.stream(brandNames).map(name -> new ApprovedBrand(name, List.of(STEEL),
                        BrandProofType.TRADEMARK_LICENSE)).toList());
    }

    @Test
    void 各种情况_没有同名的_只是别名相同_大类不重合_别人名下_不止一个_可以关联_已经关联() {
        brand(1, "甲牌", null, MaterialStatus.ENABLED, STEEL);
        brand(2, "乙牌", MILL, MaterialStatus.ENABLED, STEEL, PIPE);
        brand(3, "丙牌", OTHER, MaterialStatus.ENABLED, STEEL);
        brand(4, "丁牌", null, MaterialStatus.ENABLED, PIPE);
        brand(5, "戊牌", null, MaterialStatus.DISABLED, STEEL);
        // “己”是品牌 6 的别名：按这个词归得到品牌 6，但品牌的名称不是它
        brand(6, "己牌正名", null, MaterialStatus.ENABLED, STEEL);
        words.get(STEEL).put("己", 6L);
        // 归一以后同名：全角、大小写、空格不算差别
        brand(7, "ABC 牌", null, MaterialStatus.ENABLED, STEEL);
        words.get(STEEL).put("ａｂｃ牌", 7L);

        Map<String, Finding> findings = linker.examine(MILL,
                List.of("甲牌", "乙牌", "丙牌", "丁牌", "戊牌", "己", "ａｂｃ牌", "没有的牌", "甲牌"));

        assertThat(findings).containsOnlyKeys("甲牌", "乙牌", "丙牌", "丁牌", "戊牌", "己", "ａｂｃ牌", "没有的牌");
        assertThat(findings.get("甲牌")).isEqualTo(new Finding(LinkState.UNLINKED, 1L));
        assertThat(findings.get("乙牌")).isEqualTo(new Finding(LinkState.LINKED, 2L));
        assertThat(findings.get("丙牌")).isEqualTo(new Finding(LinkState.OWNED_BY_OTHER, 3L));
        assertThat(findings.get("丁牌")).isEqualTo(new Finding(LinkState.NO_CATEGORY_OVERLAP, null));
        assertThat(findings.get("戊牌")).as("停用的归不到").isEqualTo(new Finding(LinkState.NOT_FOUND, null));
        assertThat(findings.get("己")).as("只是别名相同不算同名").isEqualTo(new Finding(LinkState.NOT_FOUND, null));
        assertThat(findings.get("ａｂｃ牌")).isEqualTo(new Finding(LinkState.UNLINKED, 7L));
        assertThat(findings.get("没有的牌")).isEqualTo(new Finding(LinkState.NOT_FOUND, null));
        assertThat(linker.examine(MILL, List.of())).isEmpty();
    }

    @Test
    void 两个大类里各有一个同名品牌_企业两个大类都有资格时定不了_只有一个大类有资格时就是那一个() {
        brand(1, "同名牌", null, MaterialStatus.ENABLED, STEEL);
        brands.put(2L, new Brand(2L, 2L, "同名牌", false, null, null, null, MaterialStatus.ENABLED, 0));
        words.computeIfAbsent(PIPE, key -> new LinkedHashMap<>()).put("同名牌", 2L);

        assertThat(linker.examine(MILL, List.of("同名牌")).get("同名牌")).isEqualTo(new Finding(LinkState.UNLINKED, 1L));
        qualified(STEEL, PIPE);
        assertThat(linker.examine(MILL, List.of("同名牌")).get("同名牌")).isEqualTo(new Finding(LinkState.AMBIGUOUS, null));
        qualified();
        assertThat(linker.examine(MILL, List.of("同名牌")).get("同名牌"))
                .as("企业现在没有有效的资格大类").isEqualTo(new Finding(LinkState.NO_CATEGORY_OVERLAP, null));
    }

    @Test
    void 复核通过_只关联还没有登记在任何企业名下的同名品牌_带申请编号和复核人() {
        brand(1, "甲牌", null, MaterialStatus.ENABLED, STEEL);
        brand(2, "乙牌", MILL, MaterialStatus.ENABLED, STEEL);
        brand(3, "丙牌", OTHER, MaterialStatus.ENABLED, STEEL);
        brand(4, "丁牌", null, MaterialStatus.ENABLED, PIPE);

        linker.onApproved(approved("甲牌", "乙牌", "丙牌", "丁牌", "没有的牌", "甲牌"));

        ArgumentCaptor<LinkBrand> change = ArgumentCaptor.forClass(LinkBrand.class);
        ArgumentCaptor<MaterialChangeContext> context = ArgumentCaptor.forClass(MaterialChangeContext.class);
        verify(changes).apply(change.capture(), context.capture());
        assertThat(change.getValue().brandId()).isEqualTo(1L);
        assertThat(change.getValue().ownerEnterpriseId()).isEqualTo(MILL);
        assertThat(change.getValue().ownerBasis()).contains("QA-0001", "商标授权文件");
        assertThat(context.getValue().changeRef()).isEqualTo("QA-0001");
        assertThat(context.getValue().operatorId()).isEqualTo(9_100_036L);
        assertThat(context.getValue().operatorName()).isEqualTo("复核的人");
    }

    @Test
    void 复核通过_没有品牌不查字典_字典出错或关联没做成都不往外抛_没有登录的人不关联() {
        linker.onApproved(approved());
        verify(dictionary, never()).resolveAll(any(), anyCollection());

        brand(1, "甲牌", null, MaterialStatus.ENABLED, STEEL);
        brand(8, "辛牌", null, MaterialStatus.ENABLED, STEEL);
        when(changes.apply(eq(new LinkBrand(1L, MILL, "厂家资格申请 QA-0001 复核通过，归属证明：商标授权文件")), any()))
                .thenThrow(new BizException(MaterialErrorCode.STATE_CHANGED));
        assertThatCode(() -> linker.onApproved(approved("甲牌", "辛牌"))).doesNotThrowAnyException();
        verify(changes).apply(eq(new LinkBrand(8L, MILL, "厂家资格申请 QA-0001 复核通过，归属证明：商标授权文件")), any());

        when(categories.categories()).thenThrow(new IllegalStateException("品类树查不了"));
        assertThatCode(() -> linker.onApproved(approved("甲牌"))).doesNotThrowAnyException();
        assertThat(linker.statesOf(MILL, List.of(new ApplicationBrand(1L, MILL, "甲牌", List.of(STEEL),
                BrandProofType.TRADEMARK_LICENSE, List.of(), true, true)))).as("详情不带这一项").isEmpty();
    }

    @Test
    void 没有登录的复核人_不关联() {
        brand(1, "甲牌", null, MaterialStatus.ENABLED, STEEL);
        RequestContext.clear();

        linker.onApproved(approved("甲牌"));

        verify(changes, never()).apply(any(), any());
    }

    @Test
    void 详情只看现在登记着的品牌() {
        brand(1, "甲牌", null, MaterialStatus.ENABLED, STEEL);

        Map<String, LinkState> states = linker.statesOf(MILL, List.of(
                new ApplicationBrand(1L, MILL, "甲牌", List.of(STEEL), BrandProofType.TRADEMARK_LICENSE, List.of(), true,
                        true),
                new ApplicationBrand(2L, MILL, "没登记的牌", List.of(STEEL), BrandProofType.TRADEMARK_LICENSE, List.of(),
                        false, false)));

        assertThat(states).containsExactly(Map.entry("甲牌", LinkState.UNLINKED));
    }
}
