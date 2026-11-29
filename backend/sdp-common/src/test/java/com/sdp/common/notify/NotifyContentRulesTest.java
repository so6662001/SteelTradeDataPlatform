package com.sdp.common.notify;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * 通知内容的规则：不带数量、价格、金额（PRD 08 第 8 节、PV-74）。
 */
class NotifyContentRulesTest {

    private static final NotifyEvent REVIEW = NotifyEvent.UP_QUALIFICATION_REVIEW_RESULT;
    private static final NotifyEvent INVITE = NotifyEvent.DN_INVITE_SMS;

    // ---------------------------------------------------------------- 像不像数量、金额

    @ParameterizedTest
    @ValueSource(strings = {"本月销量 5000 吨", "5吨", "1,200吨", "３０吨", "12 万吨", "300公斤", "80kg", "单价 3850 元",
            "合计 12 万元", "3亿元", "二十块钱不行但 20块钱 算", "占比 80%", "占比 80％", "¥3850", "￥ 12", "$99", "3850.50",
            "均价3.5"})
    void 数字加重量或货币单位_百分比_货币符号_带小数的数字_都算(String text) {
        assertThat(NotifyContentRules.looksLikeFigure(text)).as(text).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"通过", "到期前 30 天", "2026-11-29", "订单 SO20261129001 已生效", "Q235卷板", "HRB400E",
            "第 3 批", "PG-U10", "剩余 7 天", "鞍钢股份有限公司", "邀请码 INV-8K2M", "元旦前", "吨位"})
    void 日期_天数_编号_型号_名称_不算(String text) {
        assertThat(NotifyContentRules.looksLikeFigure(text)).as(text).isFalse();
    }

    // ---------------------------------------------------------------- 发布时给的变量

    @Test
    void 变量要一个不多一个不少() {
        assertThat(NotifyContentRules.checkVariables(REVIEW, Map.of("result", "通过"))).isEmpty();
        assertThat(NotifyContentRules.checkVariables(REVIEW, Map.of())).isPresent();
        assertThat(NotifyContentRules.checkVariables(REVIEW, Map.of("result", " "))).isPresent();
        assertThat(NotifyContentRules.checkVariables(REVIEW, Map.of("result", "通过", "extra", "x"))).isPresent();
        assertThat(NotifyContentRules.checkVariables(NotifyEvent.DN_ACCEPTANCE_SCOPE_OPENED, Map.of())).isEmpty();
    }

    @Test
    void 说明里不带变量的值() {
        String secret = "本月销量 5000 吨";
        assertThat(NotifyContentRules.checkVariables(REVIEW, Map.of("result", secret)).orElseThrow())
                .doesNotContain(secret).doesNotContain("5000");
        assertThat(NotifyContentRules.checkVariables(INVITE, Map.of("inviterName", secret, "inviteCode", "A1"))
                .orElseThrow()).doesNotContain("5000");
    }

    @Test
    void 状态词只能是登记的取值() {
        NotifyVariable result = REVIEW.variables().get(0);
        assertThat(NotifyContentRules.checkValue(result, "驳回")).isEmpty();
        assertThat(NotifyContentRules.checkValue(result, "通过了")).isPresent();
        assertThat(NotifyContentRules.checkValue(result, "销量 5000 吨")).isPresent();
    }

    @Test
    void 名称不能太长_不能像数量金额_不能带花括号和换行() {
        NotifyVariable name = NotifyVariable.named("inviterName", "发出邀请的企业");
        assertThat(NotifyContentRules.checkValue(name, "鞍钢股份有限公司")).isEmpty();
        assertThat(NotifyContentRules.checkValue(name, "Q235卷板")).isEmpty();
        assertThat(NotifyContentRules.checkValue(name, "名".repeat(64))).isEmpty();
        assertThat(NotifyContentRules.checkValue(name, "名".repeat(65))).isPresent();
        assertThat(NotifyContentRules.checkValue(name, "螺纹钢 5000 吨")).isPresent();
        assertThat(NotifyContentRules.checkValue(name, "均价 3850.5")).isPresent();
        assertThat(NotifyContentRules.checkValue(name, "名称{result}")).isPresent();
        assertThat(NotifyContentRules.checkValue(name, "两行\n名称")).isPresent();
        assertThat(NotifyContentRules.checkValue(name, " 前面有空格")).isPresent();
        assertThat(NotifyContentRules.checkValue(name, "带\u0007控制字符")).isPresent();
    }

    @Test
    void 编号_日期_天数各有各的写法() {
        NotifyVariable code = NotifyVariable.ref("orderNo", "订单号");
        assertThat(NotifyContentRules.checkValue(code, "SO20261129001")).isEmpty();
        assertThat(NotifyContentRules.checkValue(code, "INV-8K2M")).isEmpty();
        assertThat(NotifyContentRules.checkValue(code, "5000 吨")).isPresent();
        assertThat(NotifyContentRules.checkValue(code, "38.5")).isEmpty();
        assertThat(NotifyContentRules.checkValue(code, "订单一")).isPresent();
        assertThat(NotifyContentRules.checkValue(code, "A".repeat(65))).isPresent();

        NotifyVariable date = NotifyVariable.date("effectiveDate", "生效日期");
        assertThat(NotifyContentRules.checkValue(date, "2026-11-29")).isEmpty();
        assertThat(NotifyContentRules.checkValue(date, "2026/11/29")).isPresent();
        assertThat(NotifyContentRules.checkValue(date, "2026-13-01")).isPresent();

        NotifyVariable days = NotifyVariable.days("daysLeft", "剩余天数");
        assertThat(NotifyContentRules.checkValue(days, "0")).isEmpty();
        assertThat(NotifyContentRules.checkValue(days, "30")).isEmpty();
        assertThat(NotifyContentRules.checkValue(days, "366")).isEmpty();
        assertThat(NotifyContentRules.checkValue(days, "367")).isPresent();
        assertThat(NotifyContentRules.checkValue(days, "5000")).isPresent();
        assertThat(NotifyContentRules.checkValue(days, "07")).isPresent();
        assertThat(NotifyContentRules.checkValue(days, "-1")).isPresent();
        assertThat(NotifyContentRules.checkValue(days, "3.5")).isPresent();
    }

    // ---------------------------------------------------------------- 模板

    @Test
    void 模板里只能用登记了的变量_花括号要成对() {
        assertThat(NotifyContentRules.checkTemplateText(REVIEW, "结果：{result}", 120)).isEmpty();
        assertThat(NotifyContentRules.checkTemplateText(REVIEW, "没有变量也可以", 120)).isEmpty();
        assertThat(NotifyContentRules.checkTemplateText(REVIEW, "结果：{reason}", 120))
                .contains(NotifyErrorCode.TEMPLATE_UNKNOWN_VARIABLE);
        assertThat(NotifyContentRules.checkTemplateText(REVIEW, "结果：{result", 120))
                .contains(NotifyErrorCode.TEMPLATE_UNKNOWN_VARIABLE);
        assertThat(NotifyContentRules.checkTemplateText(REVIEW, "结果：result}", 120))
                .contains(NotifyErrorCode.TEMPLATE_UNKNOWN_VARIABLE);
        assertThat(NotifyContentRules.checkTemplateText(REVIEW, "结果：{}", 120))
                .contains(NotifyErrorCode.TEMPLATE_UNKNOWN_VARIABLE);
        assertThat(NotifyContentRules.placeholders("{a}和{b}，再一次{a}")).containsExactly("a", "b", "a");
        assertThatThrownBy(() -> NotifyContentRules.placeholders("{a")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 模板不能为空_不能过长_不能带控制字符_不能写数量金额() {
        List<String> rejected = List.of("", "   ", "标".repeat(121), "带\u0000控制字符", "本月销量 5000 吨", "单价 3850.50",
                "货款 ¥12000", "占比 80%");
        for (String template : rejected) {
            assertThat(NotifyContentRules.checkTemplateText(REVIEW, template, 120)).as(template)
                    .contains(NotifyErrorCode.TEMPLATE_CONTENT_REJECTED);
        }
        assertThat(NotifyContentRules.checkTemplateText(REVIEW, null, 120))
                .contains(NotifyErrorCode.TEMPLATE_CONTENT_REJECTED);
        assertThat(NotifyContentRules.checkTemplateText(REVIEW, "正文可以\n分行", 1000)).isEmpty();
    }

    @Test
    void 变量后面紧跟着单位_填进值以后会成数量金额_也不许() {
        NotifyEvent renewal = NotifyEvent.UP_RENEWAL_REMINDER;
        String days = renewal.variables().stream().filter(v -> v.type() == NotifyVariableType.DAYS).findFirst()
                .orElseThrow().name();
        assertThat(NotifyContentRules.checkTemplateText(renewal, "还有 {" + days + "} 天到期", 120)).isEmpty();
        assertThat(NotifyContentRules.checkTemplateText(renewal, "共 {" + days + "}吨", 120))
                .contains(NotifyErrorCode.TEMPLATE_CONTENT_REJECTED);
        assertThat(NotifyContentRules.checkTemplateText(renewal, "共 {" + days + "} 万元", 120))
                .contains(NotifyErrorCode.TEMPLATE_CONTENT_REJECTED);
        assertThat(NotifyContentRules.checkTemplateText(renewal, "均价 {" + days + "}.{" + days + "}", 120))
                .contains(NotifyErrorCode.TEMPLATE_CONTENT_REJECTED);
        assertThat(NotifyContentRules.checkTemplateText(renewal, "¥{" + days + "}", 120))
                .contains(NotifyErrorCode.TEMPLATE_CONTENT_REJECTED);
    }

    @Test
    void 填变量_没有给的名字原样留着_值里的特殊字符不当成替换写法() {
        assertThat(NotifyContentRules.render("结果：{result}。", Map.of("result", "通过"))).isEqualTo("结果：通过。");
        assertThat(NotifyContentRules.render("{a}{b}", Map.of("a", "甲"))).isEqualTo("甲{b}");
        assertThat(NotifyContentRules.render("名称：{name}", Map.of("name", "a$1\\b"))).isEqualTo("名称：a$1\\b");
        assertThat(NotifyContentRules.render("没有变量", Map.of())).isEqualTo("没有变量");
    }
}
