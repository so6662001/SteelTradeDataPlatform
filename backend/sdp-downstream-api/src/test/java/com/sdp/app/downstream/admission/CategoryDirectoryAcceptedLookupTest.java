package com.sdp.app.downstream.admission;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.sdp.enterprise.admission.CategoryAcceptance;
import com.sdp.masterdata.category.CategoryDirectory;
import com.sdp.masterdata.category.CategoryDirectory.CategoryFacts;
import com.sdp.masterdata.category.MeasureType;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

/** 准入的受理范围问品类树：品类树的回答怎么变成准入用的回答。不连库。 */
class CategoryDirectoryAcceptedLookupTest {

    private static final CategoryFacts STEEL = new CategoryFacts(1, "CONSTRUCTION_STEEL", "建筑钢材", true, true, true,
            MeasureType.TONNAGE);
    private static final CategoryFacts AUX = new CategoryFacts(2, "AUX_MATERIAL", "配套辅材", true, true, false,
            MeasureType.QUANTITY);
    private static final CategoryFacts NOT_ACCEPTED = new CategoryFacts(3, "CEMENT", "水泥", true, false, false,
            MeasureType.TONNAGE);
    private static final CategoryFacts DISABLED = new CategoryFacts(4, "OLD_STEEL", "停用的大类", false, true, true,
            MeasureType.TONNAGE);

    private final CategoryDirectory directory = mock(CategoryDirectory.class);
    private final CategoryDirectoryAcceptedLookup lookup = new CategoryDirectoryAcceptedLookup(provider(directory));

    @Test
    void 按编码查_给的每个编码都有一项_顺序照给的_品类树里没有的是不存在() {
        List<String> codes = List.of("NO_SUCH", "AUX_MATERIAL", "CONSTRUCTION_STEEL");
        Map<String, CategoryFacts> facts = new LinkedHashMap<>();
        facts.put(STEEL.code(), STEEL);
        facts.put(AUX.code(), AUX);
        when(directory.lookup(codes)).thenReturn(facts);

        Map<String, CategoryAcceptance> found = lookup.lookup(codes);

        assertThat(found.keySet()).containsExactly("NO_SUCH", "AUX_MATERIAL", "CONSTRUCTION_STEEL");
        assertThat(found.get("NO_SUCH")).isEqualTo(CategoryAcceptance.unknown("NO_SUCH"));
        assertThat(found.get("AUX_MATERIAL"))
                .isEqualTo(new CategoryAcceptance("AUX_MATERIAL", "配套辅材", true, true, true, false));
        assertThat(found.get("CONSTRUCTION_STEEL"))
                .isEqualTo(new CategoryAcceptance("CONSTRUCTION_STEEL", "建筑钢材", true, true, true, true));
    }

    @Test
    void 按编码查_不在受理范围内的能申报但不受理_停用的不能申报也不算受理() {
        List<String> codes = List.of("CEMENT", "OLD_STEEL");
        when(directory.lookup(codes)).thenReturn(Map.of("CEMENT", NOT_ACCEPTED, "OLD_STEEL", DISABLED));

        Map<String, CategoryAcceptance> found = lookup.lookup(codes);

        assertThat(found.get("CEMENT").declarable()).isTrue();
        assertThat(found.get("CEMENT").accepted()).isFalse();
        assertThat(found.get("OLD_STEEL").exists()).isTrue();
        assertThat(found.get("OLD_STEEL").declarable()).isFalse();
        assertThat(found.get("OLD_STEEL").accepted()).as("品类树里停用的大类即使标着受理也不算受理").isFalse();
    }

    @Test
    void 按编码查_没给编码就不去问品类树() {
        assertThat(lookup.lookup(List.of())).isEmpty();
        assertThat(lookup.lookup(null)).isEmpty();
        verify(directory, never()).lookup(any());
    }

    @Test
    void 能申报的大类_照品类树的顺序_停用的不在里面_不受理的在里面() {
        when(directory.categories()).thenReturn(List.of(STEEL, DISABLED, NOT_ACCEPTED, AUX));

        assertThat(lookup.declarable()).extracting(CategoryAcceptance::categoryCode)
                .containsExactly("CONSTRUCTION_STEEL", "CEMENT", "AUX_MATERIAL");
        assertThat(lookup.declarable()).extracting(CategoryAcceptance::accepted).containsExactly(true, false, true);
    }

    private static ObjectProvider<CategoryDirectory> provider(CategoryDirectory directory) {
        return new ObjectProvider<>() {
            @Override
            public CategoryDirectory getObject() {
                return directory;
            }
        };
    }
}
