package com.sdp.common.paging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.Test;

class KeysetPagingTest {

    @Test
    void 游标编码再解码_值不变() {
        List<Object> values = List.of(LocalDate.of(2026, 11, 28), 7_300_000_000_000_000_123L, "A-01",
                LocalDateTime.of(2026, 11, 28, 9, 30, 15, 123_000_000), new BigDecimal("12.50"));
        String cursor = KeysetCursor.encode(values);
        assertThat(cursor).matches("[A-Za-z0-9_-]+");
        assertThat(KeysetCursor.decode(cursor, LocalDate.class, Long.class, String.class, LocalDateTime.class,
                BigDecimal.class)).isEqualTo(values);
    }

    @Test
    void 游标被改过或者不是这个接口的_按参数格式错误处理_提示里不带游标内容() {
        String cursor = KeysetCursor.encode(List.of(LocalDate.of(2026, 11, 28), 42L));
        for (String bad : new String[] {"", "###", cursor + "x!", cursor.substring(2),
                Base64.getUrlEncoder().encodeToString("Lnot-a-number".getBytes(StandardCharsets.UTF_8)),
                "A".repeat(2000)}) {
            assertThatThrownBy(() -> KeysetCursor.decode(bad, LocalDate.class, Long.class))
                    .as(bad.length() > 30 ? "长游标" : bad)
                    .isInstanceOfSatisfying(BizException.class, e -> {
                        assertThat(e.errorCode()).isEqualTo(CommonErrorCode.INVALID_FIELD_FORMAT);
                        assertThat(e.getMessage()).isEqualTo("分页游标无效");
                    });
        }
        assertThatThrownBy(() -> KeysetCursor.decode(null, Long.class)).isInstanceOf(BizException.class);
        // 个数不对、类型不对
        assertThatThrownBy(() -> KeysetCursor.decode(cursor, LocalDate.class)).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> KeysetCursor.decode(cursor, Long.class, Long.class)).isInstanceOf(BizException.class);
    }

    @Test
    void 不支持的类型和带控制字符的文本_不能编码() {
        assertThatThrownBy(() -> KeysetCursor.encode(List.of(new Object()))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> KeysetCursor.encode(List.of("a\u0001b"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> KeysetCursor.encode(List.of())).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 生成的条件和排序() {
        KeysetSpec desc = KeysetSpec.descending("biz_date", "id");
        assertThat(desc.predicate()).isEqualTo("(biz_date, id) < (?, ?)");
        assertThat(desc.orderBy()).isEqualTo("biz_date DESC, id DESC");
        KeysetSpec asc = KeysetSpec.ascending("t.id");
        assertThat(asc.predicate()).isEqualTo("t.id > ?");
        assertThat(asc.orderBy()).isEqualTo("t.id ASC");
        assertThat(desc.fetchSize(20)).isEqualTo(21);
    }

    @Test
    void 排序列的名字不合法_拒绝() {
        assertThatThrownBy(() -> KeysetSpec.ascending("id; DROP TABLE x")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> KeysetSpec.ascending("id DESC")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(KeysetSpec::ascending).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 一页的行数有上限() {
        KeysetSpec spec = KeysetSpec.ascending("id");
        assertThatThrownBy(() -> spec.fetchSize(0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> spec.fetchSize(KeysetSpec.MAX_PAGE_SIZE + 1)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 多取的一行用来判断有没有下一页() {
        KeysetSpec spec = KeysetSpec.ascending("id");
        KeysetPage<Long> last = spec.page(List.of(1L, 2L), 2, id -> List.of(id));
        assertThat(last.items()).containsExactly(1L, 2L);
        assertThat(last.hasMore()).isFalse();
        assertThat(last.nextCursor()).isNull();

        KeysetPage<Long> more = spec.page(List.of(1L, 2L, 3L), 2, id -> List.of(id));
        assertThat(more.items()).containsExactly(1L, 2L);
        assertThat(more.hasMore()).isTrue();
        assertThat(KeysetCursor.decode(more.nextCursor(), Long.class)).containsExactly(2L);
    }
}
