package com.sdp.common.params;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.params.ParamDefinition.ListOrder;
import com.sdp.common.params.ParamDefinition.LoosenWhen;
import com.sdp.common.params.ParamDefinition.RangeSource;
import java.math.BigDecimal;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 取值的检查、整理、显示、放宽还是收紧。 */
class ParamDefinitionTest {

    private static final ParamDefinition INT = ParamDefinition.integer("test.count", ParamGroup.OTHER, "个数")
            .defaultValue(5).unit("家").range(3, 50, RangeSource.DEV).loosenWhen(LoosenWhen.LOWER).prd("x", "x").build();
    private static final ParamDefinition PERCENT = ParamDefinition.integer("test.share", ParamGroup.OTHER, "占比")
            .defaultValue(50).unit("%").range(20, 90, RangeSource.DEV).loosenWhen(LoosenWhen.HIGHER).prd("x", "x").build();
    private static final ParamDefinition DEC = ParamDefinition.decimal("test.tolerance", ParamGroup.OTHER, "容差", 2)
            .defaultValue("0.5").unit("mm").range("0", "10", RangeSource.DEV).prd("x", "x").build();
    private static final ParamDefinition CHOICE = ParamDefinition.choice("test.grain", ParamGroup.OTHER, "粒度")
            .option("DAY", "日").option("WEEK", "周").option("MONTH", "月").defaultValue("DAY")
            .loosenWhen(LoosenWhen.LOWER).prd("x", "x").build();
    private static final ParamDefinition TIME = ParamDefinition.time("test.cutoff", ParamGroup.OTHER, "时点")
            .defaultValue("06:00").range("06:00", "10:00", RangeSource.DEV).prd("x", "x").build();
    private static final ParamDefinition ASC = ParamDefinition.intList("test.bands", ParamGroup.OTHER, "区间",
            ListOrder.ASCENDING).defaultValue("5,10,20").range(1, 1000, RangeSource.DEV).prd("x", "x").build();
    private static final ParamDefinition DESC = ParamDefinition.intList("test.days", ParamGroup.OTHER, "天数",
            ListOrder.DESCENDING).defaultValue("30,7,1").unit("天").range(1, 365, RangeSource.DEV).prd("x", "x").build();

    @Test
    void 整数_去掉首尾空白和前面的零_超出范围和不是整数的拒绝() {
        assertThat(INT.normalize(" 8 ")).isEqualTo("8");
        assertThat(INT.normalize("3")).isEqualTo("3");
        assertThat(INT.normalize("50")).isEqualTo("50");
        for (String bad : List.of("2", "51", "-5", "5.0", "5家", "五", "", " ", "99999999999", "1e1", "0x10")) {
            assertThatThrownBy(() -> INT.normalize(bad)).as(bad).isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> INT.normalize(null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> INT.normalize("2")).hasMessageContaining("3 到 50");
    }

    @Test
    void 小数_去掉多余的零_位数和范围都检查() {
        assertThat(DEC.normalize("0.50")).isEqualTo("0.5");
        assertThat(DEC.normalize("10")).isEqualTo("10");
        assertThat(DEC.normalize("10.00")).isEqualTo("10");
        assertThat(DEC.normalize("0")).isEqualTo("0");
        for (String bad : List.of("0.555", "10.01", "-0.1", "abc", "1,5", ".5")) {
            assertThatThrownBy(() -> DEC.normalize(bad)).as(bad).isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(DEC.asDecimal("0.5")).isEqualByComparingTo(new BigDecimal("0.5"));
    }

    @Test
    void 选项_只认登记的取值_不认显示的文字() {
        assertThat(CHOICE.normalize("WEEK")).isEqualTo("WEEK");
        for (String bad : List.of("周", "week", "YEAR")) {
            assertThatThrownBy(() -> CHOICE.normalize(bad)).as(bad).isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(CHOICE.label("WEEK")).isEqualTo("周");
        assertThat(CHOICE.asChoice("MONTH")).isEqualTo("MONTH");
    }

    @Test
    void 时点_写成两位的时和分_在范围里() {
        assertThat(TIME.normalize("08:30")).isEqualTo("08:30");
        assertThat(TIME.normalize("10:00")).isEqualTo("10:00");
        for (String bad : List.of("05:59", "10:01", "8:30", "08:30:00", "24:00", "0830")) {
            assertThatThrownBy(() -> TIME.normalize(bad)).as(bad).isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(TIME.asTime("08:30")).isEqualTo(LocalTime.of(8, 30));
    }

    @Test
    void 整数列表_按规定的顺序_不能重复_每项都在范围里() {
        assertThat(ASC.normalize("5, 10 ,20,50")).isEqualTo("5,10,20,50");
        assertThat(DESC.normalize("30,7,1")).isEqualTo("30,7,1");
        for (String bad : List.of("10,5", "5,5", "5,,10", "5,a", "0,5", "5,1001", ",")) {
            assertThatThrownBy(() -> ASC.normalize(bad)).as(bad).isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> DESC.normalize("1,7,30")).isInstanceOf(IllegalArgumentException.class);
        assertThat(ASC.asIntList("5,10,20")).containsExactly(5, 10, 20);
    }

    @Test
    void 显示_数值带单位() {
        assertThat(INT.label("5")).isEqualTo("5 家");
        assertThat(PERCENT.label("50")).isEqualTo("50%");
        assertThat(DEC.label("0.5")).isEqualTo("0.5 mm");
        assertThat(TIME.label("06:00")).isEqualTo("06:00");
        assertThat(CHOICE.label("没有这个选项")).isEqualTo("没有这个选项");
    }

    @Test
    void 方向_门槛调低是放宽_占比上限调高是放宽_选项越靠前越细() {
        assertThat(INT.direction("5", "4")).isEqualTo(ChangeDirection.LOOSEN);
        assertThat(INT.direction("5", "6")).isEqualTo(ChangeDirection.TIGHTEN);
        assertThat(PERCENT.direction("50", "60")).isEqualTo(ChangeDirection.LOOSEN);
        assertThat(PERCENT.direction("50", "40")).isEqualTo(ChangeDirection.TIGHTEN);
        // 选项按从细到粗登记：换到更靠前的（更细）是放宽
        assertThat(CHOICE.direction("WEEK", "DAY")).isEqualTo(ChangeDirection.LOOSEN);
        assertThat(CHOICE.direction("DAY", "MONTH")).isEqualTo(ChangeDirection.TIGHTEN);
        // 没有说明哪边是放宽的、列表类的，说不清方向
        assertThat(DEC.direction("0.5", "1")).isEqualTo(ChangeDirection.ADJUST);
        assertThat(ASC.direction("5,10,20", "5,10,30")).isEqualTo(ChangeDirection.ADJUST);
    }

    @Test
    void 定义写错了建不出来() {
        assertThatThrownBy(() -> ParamDefinition.integer("Bad Code", ParamGroup.OTHER, "x").defaultValue(1)
                .range(0, 2, RangeSource.DEV).prd("x", "x").build()).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ParamDefinition.integer("test.noRange", ParamGroup.OTHER, "x").defaultValue(1)
                .prd("x", "x").build()).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ParamDefinition.integer("test.badDefault", ParamGroup.OTHER, "x").defaultValue(9)
                .range(0, 2, RangeSource.DEV).prd("x", "x").build()).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ParamDefinition.choice("test.noOption", ParamGroup.OTHER, "x").defaultValue("A")
                .prd("x", "x").build()).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ParamDefinition.integer("test.noPrd", ParamGroup.OTHER, "x").defaultValue(1)
                .range(0, 2, RangeSource.DEV).build()).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 组里定的缺省可以被单个参数改掉() {
        assertThat(INT.feature()).isEqualTo(ParamGroup.OTHER.feature());
        assertThat(INT.reviewRequired()).isEqualTo(ParamGroup.OTHER.reviewRequired());
        assertThat(PlatformParams.TRADE_REPLACE_RATIO_MAX.feature()).isNotEqualTo(ParamGroup.TRADE.feature());
        assertThat(PlatformParams.TRADE_REPLACE_RATIO_MAX.announce()).isTrue();
        assertThat(PlatformParams.TRADE_RENEWAL_REMINDER_DAYS.reviewRequired()).isFalse();
    }
}
