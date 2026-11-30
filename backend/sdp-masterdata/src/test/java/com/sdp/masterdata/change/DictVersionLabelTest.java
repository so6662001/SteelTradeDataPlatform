package com.sdp.masterdata.change;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

class DictVersionLabelTest {

    @Test
    void 版本号是年点月点当月第几版_同一个月接着数_换月从一起() {
        LocalDate nov = LocalDate.of(2026, 11, 30);
        assertThat(DictVersionService.nextLabel("2026.11.01", nov)).isEqualTo("2026.11.02");
        assertThat(DictVersionService.nextLabel("2026.11.09", nov)).isEqualTo("2026.11.10");
        assertThat(DictVersionService.nextLabel("2026.11.99", nov)).isEqualTo("2026.11.100");
        assertThat(DictVersionService.nextLabel("2026.11.07", LocalDate.of(2026, 12, 1))).isEqualTo("2026.12.01");
        assertThat(DictVersionService.nextLabel("2026.12.03", LocalDate.of(2027, 1, 5))).isEqualTo("2027.01.01");
        assertThat(DictVersionService.nextLabel(null, nov)).isEqualTo("2026.11.01");
        assertThat(DictVersionService.nextLabel("乱写的", nov)).isEqualTo("2026.11.01");
    }

    @Test
    void 九种字典的类型和字典接口地址里的一样() {
        assertThat(Arrays.stream(DictType.values()).map(DictType::code)).containsExactly("category", "material",
                "mill", "region", "enum", "dimension-templates", "bands", "units", "dimension-values");
        assertThat(DictType.ofCode("bands")).contains(DictType.BANDS);
        assertThat(DictType.ofCode("nope")).isEmpty();
    }
}
