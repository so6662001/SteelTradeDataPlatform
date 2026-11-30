package com.sdp.enterprise.admission;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.enterprise.RepoFiles;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class InMemoryAcceptedCategoryLookupTest {

    private final InMemoryAcceptedCategoryLookup lookup = InMemoryAcceptedCategoryLookup.prototypeCatalog();

    @Test
    void 默认清单_八个钢材大类和配套辅材受理_五个非钢材示例不受理() {
        List<CategoryAcceptance> options = lookup.declarable();

        assertThat(options).hasSize(14);
        assertThat(options.stream().filter(CategoryAcceptance::steel).map(CategoryAcceptance::name).toList())
                .containsExactly("建筑钢材", "热轧板卷", "中厚板", "冷轧及涂镀", "管材", "型钢", "优特钢", "不锈钢");
        assertThat(options.stream().filter(CategoryAcceptance::steel)).allMatch(CategoryAcceptance::accepted);
        assertThat(options.stream().filter(option -> !option.steel() && option.accepted())
                .map(CategoryAcceptance::name).toList()).containsExactly("配套辅材");
        assertThat(options.stream().filter(option -> !option.accepted()).map(CategoryAcceptance::name).toList())
                .containsExactly("水泥", "五金工具", "电线电缆", "砂石", "焊材");
        assertThat(options).allSatisfy(option -> assertThat(option.categoryCode()).matches("[A-Z0-9_]{1,32}"));
    }

    @Test
    void 默认清单里的名称在原型里都找得到() {
        String mock = RepoFiles.read("docs/prototype/assets/js/mock.js");
        String page = RepoFiles.read("docs/prototype/admin/ns-downstream.html");
        for (CategoryAcceptance option : lookup.declarable()) {
            if (option.accepted()) {
                assertThat(mock).as(option.name()).contains(option.name());
            } else {
                assertThat(page).as(option.name()).contains(option.name());
            }
        }
    }

    @Test
    void 给的每个编码都有结果_清单里没有的回不存在() {
        Map<String, CategoryAcceptance> found = lookup.lookup(List.of("STEEL_PIPE", "NS_CEMENT", "NO_SUCH"));

        assertThat(found).containsOnlyKeys("STEEL_PIPE", "NS_CEMENT", "NO_SUCH");
        assertThat(found.get("STEEL_PIPE")).isEqualTo(new CategoryAcceptance("STEEL_PIPE", "管材", true, true, true, true));
        assertThat(found.get("NS_CEMENT").accepted()).isFalse();
        assertThat(found.get("NS_CEMENT").declarable()).isTrue();
        assertThat(found.get("NO_SUCH")).isEqualTo(CategoryAcceptance.unknown("NO_SUCH"));
        assertThat(found.get("NO_SUCH").declarable()).isFalse();
        assertThat(lookup.lookup(List.of())).isEmpty();
    }

    @Test
    void 停用的大类查得到但不在可选项里() {
        InMemoryAcceptedCategoryLookup custom = new InMemoryAcceptedCategoryLookup(List.of(
                new CategoryAcceptance("A", "启用的", true, true, true, true),
                new CategoryAcceptance("B", "停用的", true, false, false, false)));

        assertThat(custom.declarable().stream().map(CategoryAcceptance::categoryCode).toList()).containsExactly("A");
        assertThat(custom.lookup(List.of("B")).get("B").exists()).isTrue();
        assertThat(custom.lookup(List.of("B")).get("B").declarable()).isFalse();
    }

    @Test
    void 清单本身不合规的建不出来() {
        assertThatThrownBy(() -> new InMemoryAcceptedCategoryLookup(List.of(
                new CategoryAcceptance("A", "甲", true, true, true, true),
                new CategoryAcceptance("A", "乙", true, true, true, true))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new InMemoryAcceptedCategoryLookup(List.of(CategoryAcceptance.unknown("A"))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CategoryAcceptance("A", "停用却受理", true, false, true, true))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CategoryAcceptance(" ", "没有编码", true, true, true, true))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(new CategoryAcceptance("A", null, true, true, true, true).name()).isEqualTo("A");
    }
}
