package com.sdp.common.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AuditValuesTest {

    @ParameterizedTest
    @ValueSource(strings = {"secret", "appSecret", "app_secret", "password", "loginPwd", "accessToken", "api_key",
            "ApiKey", "private-key", "credential", "密钥", "应用密钥", "登录口令", "密码", "访问令牌", "私钥"})
    void 名字像密钥口令令牌的_值一律屏蔽_平台参数入口也一样(String name) {
        AuditValues values = AuditValues.builder().put(name, "sk_live_9f8e7d6c5b4a").build();
        AuditValues asParam = AuditValues.builder().platformParam(name, "sk_live_9f8e7d6c5b4a").build();

        assertThat(values.asMap()).containsEntry(name, AuditValues.MASKED);
        assertThat(asParam.asMap()).containsEntry(name, AuditValues.MASKED);
        assertThat(values.toJson()).doesNotContain("sk_live");
        assertThat(asParam.toJson()).doesNotContain("sk_live");
    }

    @ParameterizedTest
    @ValueSource(strings = {"price", "unitPrice", "unit_price", "amount", "totalAmount", "qty", "quantity", "weight",
            "sales", "stock", "inventory", "customerName", "单价", "价格", "成交价", "金额", "数量", "重量", "吨位", "销量",
            "库存", "客户名称", "余额", "货款"})
    void 名字像价格金额数量客户的_值屏蔽_只留下这一项变过(String name) {
        AuditValues text = AuditValues.builder().put(name, "华东某某钢贸有限公司").build();
        AuditValues number = AuditValues.builder().put(name, 3521L).build();

        assertThat(text.asMap()).containsEntry(name, AuditValues.MASKED);
        assertThat(number.asMap()).containsEntry(name, AuditValues.MASKED);
        assertThat(number.toJson()).doesNotContain("3521");
    }

    @ParameterizedTest
    @ValueSource(strings = {"3521.50", "-12.5", "1,234.56", "0.8", "12.5%", " 3521.50 "})
    void 值看上去是带小数的数字_不管名字是什么都屏蔽(String value) {
        AuditValues values = AuditValues.builder().put("备注", value).build();

        assertThat(values.asMap()).containsEntry("备注", AuditValues.MASKED);
    }

    @Test
    void 平台自己的参数照原样记_带小数也记() {
        AuditValues values = AuditValues.builder()
                .platformParam("披露门槛·最少企业数", "5")
                .platformParam("奖励单价系数", "0.8")
                .platformParam("价格闸口", "关闭")
                .build();

        assertThat(values.asMap()).containsExactly(
                Map.entry("披露门槛·最少企业数", "5"), Map.entry("奖励单价系数", "0.8"), Map.entry("价格闸口", "关闭"));
    }

    @Test
    void 普通的状态编码整数日期照原样记_顺序是放进来的顺序() {
        AuditValues values = AuditValues.builder()
                .put("状态", "ENABLED")
                .put("版本", 12L)
                .put("启用", true)
                .put("出口", QueryChannel.EXPORT)
                .put("生效日", LocalDate.of(2027, 1, 1))
                .put("审核时间", LocalDateTime.of(2026, 11, 29, 10, 5, 0))
                .putCodes("角色", List.of("ADMIN", "AUDITOR"))
                .put("备注", (String) null)
                .build();

        assertThat(values.asMap()).containsExactly(
                Map.entry("状态", "ENABLED"), Map.entry("版本", "12"), Map.entry("启用", "是"),
                Map.entry("出口", "EXPORT"), Map.entry("生效日", "2027-01-01"),
                Map.entry("审核时间", "2026-11-29 10:05:00"), Map.entry("角色", "ADMIN,AUDITOR"),
                Map.entry("备注", "（空）"));
        assertThat(values.toJson()).startsWith("{\"状态\":\"ENABLED\",\"版本\":\"12\"");
    }

    @Test
    void 密钥只能记编号_像密钥本身的按屏蔽处理() {
        AuditValues values = AuditValues.builder()
                .keyRef("密钥编号", "K-20261129-7c21")
                .keyRef("旧密钥编号", "K-…7c21")
                .keyRef("太长的", "c2tfbGl2ZV85ZjhlN2Q2YzViNGEzMjEwZmVkY2JhOTg3NjU0MzIxMA")
                .keyRef("带等号的", "c2tfbGl2ZQ==")
                .build();

        assertThat(values.asMap()).containsEntry("密钥编号", "K-20261129-7c21")
                .containsEntry("旧密钥编号", "K-…7c21")
                .containsEntry("太长的", AuditValues.MASKED)
                .containsEntry("带等号的", AuditValues.MASKED);
    }

    @Test
    void 每个值限长_超出的截断并带省略号() {
        AuditValues values = AuditValues.builder().put("说明", "长".repeat(500)).build();

        String stored = values.asMap().get("说明");
        assertThat(stored).hasSize(AuditValues.MAX_VALUE_LENGTH).endsWith("…");
    }

    @Test
    void 项数有上限_多出来的只记个数() {
        AuditValues.Builder builder = AuditValues.builder();
        for (int i = 0; i < AuditValues.MAX_ENTRIES + 7; i++) {
            builder.put("项" + i, "v");
        }
        AuditValues values = builder.build();

        assertThat(values.asMap()).hasSize(AuditValues.MAX_ENTRIES + 1)
                .containsEntry(AuditValues.OVERFLOW_NAME, "其余 7 项没有记录");
        assertThat(values.toJson().getBytes(java.nio.charset.StandardCharsets.UTF_8).length).isLessThan(65535);
    }

    @Test
    void 写满也放得进审计库的TEXT列() {
        AuditValues.Builder builder = AuditValues.builder();
        for (int i = 0; i < AuditValues.MAX_ENTRIES + 1; i++) {
            builder.put("名".repeat(AuditValues.MAX_NAME_LENGTH - 2) + i, "\uD83D\uDE00".repeat(300));
        }

        assertThat(builder.build().toJson().getBytes(java.nio.charset.StandardCharsets.UTF_8).length)
                .isLessThan(65535);
    }

    @Test
    void 写成JSON时引号反斜杠换行都转义() {
        AuditValues values = AuditValues.builder().put("说明", "a\"b\\c\nd\u0001").build();

        assertThat(values.toJson()).isEqualTo("{\"说明\":\"a\\\"b\\\\c\\nd\\u0001\"}");
    }

    @Test
    void 没有内容时是空_JSON为null() {
        assertThat(AuditValues.builder().build().isEmpty()).isTrue();
        assertThat(AuditValues.none().toJson()).isNull();
    }

    @Test
    void 名字不能为空() {
        assertThatThrownBy(() -> AuditValues.builder().put(" ", "x")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AuditValues.builder().keyRef(null, "x")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 打印出来不带内容() {
        AuditValues values = AuditValues.builder().put("状态", "ENABLED").build();

        assertThat(values.toString()).doesNotContain("ENABLED").doesNotContain("状态");
    }

    /**
     * 接口形状的守卫：放值的方法只收文字、整数、是否、枚举、日期和编码的集合。
     * 有人加了收小数或任意对象的方法，金额和数量就有地方放了，这里会失败。
     */
    @Test
    void 没有接收小数和任意对象的入口() {
        List<Class<?>> forbidden = List.of(BigDecimal.class, Number.class, Object.class, double.class, float.class,
                Double.class, Float.class, Map.class, byte[].class, char[].class);

        for (Method method : AuditValues.Builder.class.getDeclaredMethods()) {
            if (!Modifier.isPublic(method.getModifiers())) {
                continue;
            }
            assertThat(Arrays.asList(method.getParameterTypes())).as(method.toString())
                    .doesNotContainAnyElementsOf(forbidden);
        }
    }
}
