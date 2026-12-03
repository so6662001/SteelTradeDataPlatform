package com.sdp.access.price;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.error.BizException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class PriceScopeTest {

    private static void assertInvalid(List<String> categories, List<String> products, List<String> mills,
            List<String> warehouses) {
        assertThatThrownBy(() -> PriceScope.normalized(categories, products, mills, warehouses))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.errorCode())
                        .isEqualTo(PriceUploadErrorCode.PRICE_UPLOAD_SCOPE_INVALID));
    }

    private static List<String> numbers(int from, int count) {
        List<String> values = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            values.add(String.valueOf(from + i));
        }
        return values;
    }

    @Test
    void 收拾规整_去首尾空白_去重_排序_没给的维度是不限() {
        PriceScope scope = PriceScope.normalized(List.of(" PIPE ", "HOT_ROLLED_COIL", "PIPE"),
                List.of("700102", "700101"), null, List.of("WH02", " WH01", "WH02"));

        assertThat(scope.categories()).containsExactly("HOT_ROLLED_COIL", "PIPE");
        assertThat(scope.products()).containsExactly("700101", "700102");
        assertThat(scope.mills()).isEmpty();
        assertThat(scope.warehouses()).containsExactly("WH01", "WH02");
        assertThat(scope.unrestricted()).isFalse();
    }

    @Test
    void 换了先后算同一个范围() {
        assertThat(PriceScope.normalized(List.of("PIPE", "SECTION_STEEL"), List.of(), List.of("2", "1"), List.of()))
                .isEqualTo(PriceScope.normalized(List.of("SECTION_STEEL", "PIPE"), null, List.of("1", "2"), null));
    }

    @Test
    void 四个维度都没给就是不限() {
        assertThat(PriceScope.normalized(null, null, null, null)).isEqualTo(PriceScope.UNRESTRICTED);
        assertThat(PriceScope.normalized(List.of(), List.of(), List.of(), List.of()).unrestricted()).isTrue();
    }

    @Test
    void 写法不对的报3975() {
        assertInvalid(List.of("pipe"), null, null, null);
        assertInvalid(List.of("PIPE;DROP"), null, null, null);
        assertInvalid(Arrays.asList("PIPE", null), null, null, null);
        assertInvalid(null, List.of("0700101"), null, null);
        assertInvalid(null, List.of("螺纹钢"), null, null);
        assertInvalid(null, null, List.of("-1"), null);
        assertInvalid(null, null, List.of("12345678901234567890"), null);
        assertInvalid(null, null, null, List.of("  "));
        assertInvalid(null, null, null, List.of("WH\n01"));
        assertInvalid(null, null, null, List.of("W".repeat(PriceScope.MAX_VALUE_LENGTH + 1)));
    }

    @Test
    void 仓库是ERP自己的编码_中文和符号都行_最长64个字符() {
        PriceScope scope = PriceScope.normalized(null, null, null,
                List.of("一号库", "WH-01/A", "W".repeat(PriceScope.MAX_VALUE_LENGTH)));

        assertThat(scope.warehouses()).hasSize(3).contains("一号库", "WH-01/A");
    }

    @Test
    void 太多的报3975_刚好到上限的可以() {
        List<String> categories = new ArrayList<>();
        for (int i = 0; i < PriceScope.MAX_CATEGORIES; i++) {
            categories.add("C" + i);
        }
        assertThat(PriceScope.normalized(categories, numbers(1, PriceScope.MAX_VALUES),
                numbers(1, PriceScope.MAX_VALUES), numbers(1, PriceScope.MAX_VALUES)).categories())
                .hasSize(PriceScope.MAX_CATEGORIES);

        categories.add("ONE_MORE");
        assertInvalid(categories, null, null, null);
        assertInvalid(null, numbers(1, PriceScope.MAX_VALUES + 1), null, null);
        assertInvalid(null, null, numbers(1, PriceScope.MAX_VALUES + 1), null);
        assertInvalid(null, null, null, numbers(1, PriceScope.MAX_VALUES + 1));
    }

    @Test
    void 在不在范围里_维度之间都要满足_维度里面在清单里就行() {
        PriceScope scope = new PriceScope(List.of("PIPE", "SECTION_STEEL"), List.of(), List.of("730001"),
                List.of("WH01"));

        assertThat(scope.covers("PIPE", "700501", "730001", "WH01")).isTrue();
        assertThat(scope.covers("SECTION_STEEL", null, "730001", "WH01")).as("品名没限定，不知道也不要紧").isTrue();
        assertThat(scope.covers("HOT_ROLLED_COIL", "700201", "730001", "WH01")).as("大类不在").isFalse();
        assertThat(scope.covers("PIPE", "700501", "730002", "WH01")).as("品牌不在").isFalse();
        assertThat(scope.covers("PIPE", "700501", "730001", "WH02")).as("仓库不在").isFalse();
        assertThat(PriceScope.UNRESTRICTED.covers(null, null, null, null)).as("都不限").isTrue();
    }

    @Test
    void 限定了的维度上不知道这一行是什么_算不在范围里() {
        PriceScope scope = new PriceScope(List.of("PIPE"), List.of("700501"), List.of("730001"), List.of("WH01"));

        assertThat(scope.covers(null, "700501", "730001", "WH01")).isFalse();
        assertThat(scope.covers("PIPE", null, "730001", "WH01")).isFalse();
        assertThat(scope.covers("PIPE", "700501", null, "WH01")).isFalse();
        assertThat(scope.covers("PIPE", "700501", "730001", null)).isFalse();
    }
}
