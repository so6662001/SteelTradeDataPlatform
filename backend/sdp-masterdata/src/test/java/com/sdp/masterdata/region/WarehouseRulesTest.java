package com.sdp.masterdata.region;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.masterdata.region.WarehouseDuplicates.Candidate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * 标准仓库不碰数据库的几条规则：名称的归一、疑似重复的判断、状态之间能怎么转。
 */
class WarehouseRulesTest {

    // ---------------------------------------------------------------- 归一（MD-02：别名用于自动匹配）

    @ParameterizedTest
    @CsvSource({
            "望亭 1 号库, 望亭1号库",
            "望亭１号库, 望亭1号库",
            "'  苏州 望亭库 ', 苏州望亭库",
            "望亭　物流库, 望亭物流库",
            "ABC钢材库, abc钢材库",
            "ＡＢＣ钢材库, abc钢材库",
            "望亭库（东门）, 望亭库(东门)",
    })
    void 名称归一_全角转半角_去空白_转小写(String raw, String expected) {
        assertThat(WarehouseNames.normalize(raw)).isEqualTo(expected);
    }

    @Test
    void 名称归一_标点不去掉_两个只差标点的名称不算同一个() {
        assertThat(WarehouseNames.normalize("望亭库-1")).isNotEqualTo(WarehouseNames.normalize("望亭库1"));
        assertThat(WarehouseNames.normalize(null)).isEmpty();
        assertThat(WarehouseNames.normalize(" \t　")).isEmpty();
    }

    @Test
    void 地址归一_在名称归一的基础上去掉标点() {
        assertThat(WarehouseNames.normalizeAddress("相城区望亭镇迎湖路 88 号")).isEqualTo("相城区望亭镇迎湖路88号");
        assertThat(WarehouseNames.normalizeAddress("相城区，望亭镇-迎湖路８８号。")).isEqualTo("相城区望亭镇迎湖路88号");
        assertThat(WarehouseNames.normalizeAddress(null)).isEmpty();
    }

    // ---------------------------------------------------------------- 疑似重复

    @Test
    void 疑似重复_原型的例子_同市两个仓库的地址一个是另一个的开头() {
        String a = WarehouseNames.normalizeAddress("相城区望亭镇迎湖路 88 号");
        String b = WarehouseNames.normalizeAddress("相城区望亭镇迎湖路 88 号东门");

        assertThat(WarehouseDuplicates.find(2L, b, List.of(new Candidate(1L, a)))).contains(1L);
        assertThat(WarehouseDuplicates.find(1L, a, List.of(new Candidate(2L, b)))).contains(2L);
        assertThat(WarehouseDuplicates.find(3L, a, List.of(new Candidate(1L, a)))).contains(1L);
    }

    @Test
    void 疑似重复_不和自己比_有几个时取最早建的() {
        String address = "相城区望亭镇迎湖路88号";

        assertThat(WarehouseDuplicates.find(1L, address, List.of(new Candidate(1L, address)))).isEmpty();
        assertThat(WarehouseDuplicates.find(9L, address,
                List.of(new Candidate(5L, address), new Candidate(3L, address), new Candidate(9L, address))))
                .contains(3L);
    }

    @Test
    void 疑似重复_地址太短或者不一样的不算() {
        assertThat(WarehouseDuplicates.find(2L, "相城区望亭镇", List.of(new Candidate(1L, "相城区望亭镇")))).isEmpty();
        assertThat(WarehouseDuplicates.find(2L, "", List.of(new Candidate(1L, "")))).isEmpty();
        assertThat(WarehouseDuplicates.find(2L, "相城区望亭镇迎湖路88号", List.of(new Candidate(1L, "相城区望亭镇"))))
                .isEmpty();
        assertThat(WarehouseDuplicates.find(2L, "相城区望亭镇迎湖路88号",
                List.of(new Candidate(1L, "相城区望亭镇迎湖路89号")))).isEmpty();
        assertThat(WarehouseDuplicates.find(2L, "相城区望亭镇迎湖路88号", List.of())).isEmpty();
    }

    // ---------------------------------------------------------------- 状态转换

    @ParameterizedTest
    @CsvSource({
            "ENABLED, DISABLED, true",
            "DISABLED, ENABLED, true",
            "ENABLED, MERGED, true",
            "DISABLED, MERGED, true",
            "MERGED, ENABLED, false",
            "MERGED, DISABLED, false",
            "ENABLED, ENABLED, false",
            "DISABLED, DISABLED, false",
            "MERGED, MERGED, false",
    })
    void 状态转换_启用和停用互转_都能转成已合并_已合并是终态(WarehouseStatus from, WarehouseStatus to, boolean allowed) {
        assertThat(from.canChangeTo(to)).isEqualTo(allowed);
    }

    @Test
    void 仓库所在地_统计只到省和地级_县级不带出去() {
        WarehouseLocation location = new WarehouseLocation(1L, "WH-320500-001", "320000", "320500", "320507");

        assertThat(location.statRegion()).isEqualTo(new StatRegion("320000", "320500"));
    }
}
