package com.sdp.masterdata.dict;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.error.BizException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class DictVersionRuleTest {

    @Test
    void 三种字典在标签后面各拼一段() {
        assertThat(DictVersionRule.region("2026.11.01", 3)).isEqualTo("2026.11.01-r3");
        assertThat(DictVersionRule.enums("2026.11.01", "1a2b3c4d")).isEqualTo("2026.11.01-e1a2b3c4d");
        assertThat(DictVersionRule.templates("2026.12.02", 15)).isEqualTo("2026.12.02-c15");
    }

    @Test
    void 拼出来的版本号自己过得了写法的检查() {
        // 标签最长 16 个字符（md_dict_version.version_label），后面拼的序号按 64 位整数的最大值算
        String longest = DictVersionRule.templates("2026.11.01234567", Long.MAX_VALUE);
        assertThat(longest.length()).isLessThanOrEqualTo(DictVersionRule.MAX_LENGTH);
        assertThat(DictVersionRule.requireWellFormed(longest)).isEqualTo(longest);
        assertThat(DictVersionRule.requireWellFormed(DictVersionRule.region("2026.11.01", Long.MAX_VALUE)))
                .startsWith("2026.11.01-r");
        assertThat(DictVersionRule.requireWellFormed(DictVersionRule.enums("2026.11.01", DictEnums.fingerprint())))
                .startsWith("2026.11.01-e");
    }

    @ParameterizedTest
    @ValueSource(strings = {"2026.11.01", "2026.11.01-r3", "BD-2026.11", "v7", "1"})
    void 看上去是版本号的都收(String version) {
        assertThat(DictVersionRule.requireWellFormed(version)).isEqualTo(version);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "2026.11.01 ", " 2026.11.01", "2026/11/01", "2026.11.01;drop", "版本一",
            "-r3", ".1", "2026.11.01\n", "2026.11.01%", "a b",
            "12345678901234567890123456789012345678901"})
    void 写法不对的按版本号的写法不对拒绝(String version) {
        assertThatThrownBy(() -> DictVersionRule.requireWellFormed(version))
                .isInstanceOfSatisfying(BizException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(DictErrorCode.DICT_VERSION_INVALID));
    }

    @Test
    void 空值也拒绝() {
        assertThatThrownBy(() -> DictVersionRule.requireWellFormed(null)).isInstanceOf(BizException.class);
    }
}
