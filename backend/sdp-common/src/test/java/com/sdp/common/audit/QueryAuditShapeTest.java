package com.sdp.common.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.error.ErrorCode;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * “查询审计不记录返回的数值”的守卫：从接口形状上看，没有地方能放结果。
 */
class QueryAuditShapeTest {

    /** 查询审计里允许出现的类型：编码、标识、整数的个数、是与否、日期，和它们的集合。 */
    private static final Set<Class<?>> ALLOWED = Set.of(
            String.class, int.class, Integer.class, long.class, Long.class, boolean.class, LocalDate.class,
            QueryChannel.class, QueryConditions.class, AuditActor.class, ErrorCode.class,
            List.class, Map.class, Collection.class,
            QueryAuditEntry.class, QueryAuditEntry.Builder.class, QueryConditions.Builder.class, void.class);

    @Test
    void 查询审计的字段和方法里只有编码标识整数日期_没有小数和任意对象() {
        for (Class<?> type : List.of(QueryAuditEntry.class, QueryAuditEntry.Builder.class, QueryConditions.class,
                QueryConditions.Builder.class)) {
            for (Field field : type.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers())) {
                    continue;
                }
                assertAllowed(type.getSimpleName() + "." + field.getName(), field.getGenericType());
            }
            for (Method method : type.getDeclaredMethods()) {
                if (!Modifier.isPublic(method.getModifiers()) || method.isSynthetic()) {
                    continue;
                }
                String where = type.getSimpleName() + "." + method.getName() + "()";
                assertAllowed(where, method.getGenericReturnType());
                for (Type parameter : method.getGenericParameterTypes()) {
                    assertAllowed(where, parameter);
                }
            }
        }
    }

    @Test
    void 记查询审计的入口只收查询审计条目() {
        for (Method method : QueryAuditRecorder.class.getDeclaredMethods()) {
            assertThat(method.getParameterTypes()).as(method.getName()).containsExactly(QueryAuditEntry.class);
            assertThat(method.getReturnType()).isEqualTo(void.class);
        }
    }

    @Test
    void 查询条件写成JSON_各项顺序固定_只有条件() {
        QueryConditions conditions = QueryConditions.builder()
                .view("REGION_SALES")
                .metrics(List.of("SALES_VOLUME", "ENTERPRISE_COUNT"))
                .dimensions(List.of("REGION", "CATEGORY"))
                .granularity("MONTH")
                .dateRange(LocalDate.of(2026, 9, 1), LocalDate.of(2026, 11, 30))
                .filter("REGION", List.of("EAST", "NORTH"))
                .filter("CATEGORY", List.of("REBAR"))
                .build();

        assertThat(conditions.toJson()).isEqualTo("{\"view\":\"REGION_SALES\","
                + "\"metrics\":[\"SALES_VOLUME\",\"ENTERPRISE_COUNT\"],\"dimensions\":[\"REGION\",\"CATEGORY\"],"
                + "\"granularity\":\"MONTH\",\"dateFrom\":\"2026-09-01\",\"dateTo\":\"2026-11-30\","
                + "\"filters\":{\"REGION\":[\"EAST\",\"NORTH\"],\"CATEGORY\":[\"REBAR\"]}}");
    }

    @Test
    void 编码太长或者条件大到记不下来_直接报错() {
        assertThatThrownBy(() -> QueryConditions.builder().view("V".repeat(65)).build())
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> QueryConditions.builder().filter("F", List.of("x".repeat(65))).build())
                .isInstanceOf(IllegalArgumentException.class);

        List<String> many = new ArrayList<>();
        for (int i = 0; i < 400; i++) {
            many.add("CODE_" + "9".repeat(50) + i);
        }
        assertThatThrownBy(() -> QueryConditions.builder().view("V").filter("F", many).build())
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("太长");
    }

    @Test
    void 条目要有出口和条件_单元格数要讲得通() {
        QueryConditions conditions = QueryConditions.builder().view("V").build();

        assertThatThrownBy(() -> QueryAuditEntry.builder(null, conditions).build())
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> QueryAuditEntry.builder(QueryChannel.DASHBOARD, null).build())
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> QueryAuditEntry.builder(QueryChannel.DASHBOARD, conditions).cells(3, 4).build())
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> QueryAuditEntry.builder(QueryChannel.DASHBOARD, conditions).cells(-1, 0).build())
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> QueryAuditEntry.builder(QueryChannel.EXPORT, conditions).export("E1", -1).build())
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> QueryAuditEntry.builder(QueryChannel.DASHBOARD, conditions)
                .maskedBreakdown(Map.of("原因".repeat(30), 1)).build()).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 条目记下出口_是否含价格_版本_单元格数_屏蔽原因_导出_错误码() {
        QueryAuditEntry entry = QueryAuditEntry.builder(QueryChannel.EXPORT,
                        QueryConditions.builder().view("V").build())
                .includesPrice(true).buyer(77L).memberVersion("MV-12").paramVersion(3)
                .cells(120, 18).maskedBreakdown(Map.of("TOO_FEW_ENTERPRISES", 15, "DOMINANCE", 3))
                .export("EXP-20261129-01", 102)
                .rejected(CommonErrorCode.FORBIDDEN)
                .build();

        assertThat(entry.channel()).isEqualTo(QueryChannel.EXPORT);
        assertThat(entry.includesPrice()).isTrue();
        assertThat(entry.buyerId()).isEqualTo(77L);
        assertThat(entry.memberVersion()).isEqualTo("MV-12");
        assertThat(entry.paramVersion()).isEqualTo(3);
        assertThat(entry.hitCells()).isEqualTo(120);
        assertThat(entry.maskedCells()).isEqualTo(18);
        assertThat(entry.maskedBreakdown()).containsExactly(
                Map.entry("DOMINANCE", 3), Map.entry("TOO_FEW_ENTERPRISES", 15));
        assertThat(entry.exportNo()).isEqualTo("EXP-20261129-01");
        assertThat(entry.exportRows()).isEqualTo(102);
        assertThat(entry.errorCode()).isEqualTo(1102);
    }

    @Test
    void 导出和定时发送算离开平台_当场写() {
        assertThat(QueryChannel.EXPORT.leavesPlatform()).isTrue();
        assertThat(QueryChannel.SCHEDULED_DELIVERY.leavesPlatform()).isTrue();
        assertThat(QueryChannel.DASHBOARD.leavesPlatform()).isFalse();
        assertThat(QueryChannel.MULTIDIM_QUERY.leavesPlatform()).isFalse();
        assertThat(QueryChannel.OPEN_API.leavesPlatform()).isFalse();
    }

    private static void assertAllowed(String where, Type type) {
        if (type instanceof ParameterizedType parameterized) {
            assertAllowed(where, parameterized.getRawType());
            for (Type argument : parameterized.getActualTypeArguments()) {
                assertAllowed(where, argument);
            }
            return;
        }
        assertThat(ALLOWED).as(where + " 用了查询审计里不允许的类型 " + type.getTypeName()).contains((Class<?>) type);
    }
}
