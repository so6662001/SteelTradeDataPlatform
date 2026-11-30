package com.sdp.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.error.BizException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * IP 白名单的格式校验（PG-D02 DN-12：支持 IPv4、IPv6 与 CIDR；DN-130：不合规范的阻断保存）和网关用的匹配。
 */
class IpWhitelistTest {

    @ParameterizedTest
    @ValueSource(strings = {
            // 原型示例数据里的两条
            "203.0.113.24", "198.51.100.0/24",
            "0.0.0.0", "255.255.255.255", "10.0.0.0/8", "172.16.0.0/12", "192.168.1.128/25", "192.168.1.1/32",
            "128.0.0.0/1",
            // IPv6：全写、压缩、开头或结尾压缩、大写、带 IPv4 尾巴、网段
            "2001:db8:0:0:0:0:0:1", "2001:db8::1", "::1", "::", "fe80::", "2001:DB8::A", "2001:db8::/32",
            "2001:db8:abcd:12::/64", "::ffff:192.0.2.1", "64:ff9b::192.0.2.33", "2001:db8::1/128",
            "1:2:3:4:5:6:7:8", "1:2:3:4:5:6:1.2.3.4", "8000::/1",
            // 前后的空白不算
            "  203.0.113.24  "})
    void 写得对的(String text) {
        assertThat(IpWhitelist.valid(text)).as(text).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "", " ", "abc", "example.com", "localhost",
            // IPv4：段数不对、超过 255、前导零、负号、十六进制、多余的点
            "1.2.3", "1.2.3.4.5", "256.1.1.1", "1.2.3.999", "01.2.3.4", "1.2.3.04", "-1.2.3.4", "0x1.2.3.4",
            "1.2.3.", ".1.2.3", "1..2.3", "1.2.3.4 5",
            // 网段：前缀不是数字、超范围、是 0、主机位不是 0、多个斜杠、前导零
            "10.0.0.0/", "10.0.0.0/a", "10.0.0.0/33", "0.0.0.0/0", "10.0.0.1/8", "198.51.100.7/24",
            "10.0.0.0/8/8", "/8", "10.0.0.0/08", "10.0.0.0/-1", "10.0.0.0 /8",
            // IPv6：两个双冒号、段太长、组数不对、非法字符、单个冒号开头结尾、IPv4 尾巴位置不对、带方括号或网卡名
            "1::2::3", "12345::1", "1:2:3:4:5:6:7", "1:2:3:4:5:6:7:8:9", "g::1", ":1:2:3:4:5:6:7", "1:2:3:4:5:6:7:",
            "1.2.3.4::", "::1.2.3.4:5", "1:2:3:4:5:6:7:1.2.3.4", "::1.2.3", "[::1]", "fe80::1%eth0",
            "1::2:3:4:5:6:7:8", ":::", "::/0", "2001:db8::1/64", "2001:db8::/129",
            // 范围写法、带端口、通配符：都不支持
            "10.0.0.1-10.0.0.9", "10.0.0.1:8080", "10.0.0.*"})
    void 写得不对的(String text) {
        assertThat(IpWhitelist.valid(text)).as(text).isFalse();
        assertThatThrownBy(() -> IpWhitelist.parse(List.of("203.0.113.24", text))).as(text)
                .isInstanceOfSatisfying(BizException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(AccessErrorCode.ACCESS_WHITELIST_INVALID));
    }

    @Test
    void 空的那一条也算不对_null也是() {
        assertThat(IpWhitelist.valid(null)).isFalse();
        List<String> withNull = new ArrayList<>();
        withNull.add(null);
        assertThatThrownBy(() -> IpWhitelist.parse(withNull)).isInstanceOf(BizException.class);
    }

    @Test
    void 超过六十四个字符的直接不认() {
        assertThat(IpWhitelist.valid("1".repeat(65))).isFalse();
    }

    @Test
    void 没有填就是空名单() {
        assertThat(IpWhitelist.parse(null).isEmpty()).isTrue();
        assertThat(IpWhitelist.parse(List.of()).size()).isZero();
        assertThat(IpWhitelist.parse(List.of()).contains("203.0.113.24")).isFalse();
    }

    @Test
    void 存的是规范写法_IPv6小写压缩_映射的IPv4还原_顺序照填写的() {
        IpWhitelist list = IpWhitelist.parse(List.of(" 203.0.113.24 ", "2001:DB8:0:0:0:0:0:1", "::ffff:192.0.2.1",
                "2001:db8:0:0:1:0:0:1", "0:0:0:0:0:0:0:0", "FE80:0:0:0:0:0:0:0/10", "198.51.100.0/24",
                "1:0:0:2:0:0:0:3", "2001:db8:0:1:1:1:1:1"));
        assertThat(list.entries()).containsExactly("203.0.113.24", "2001:db8::1", "192.0.2.1", "2001:db8::1:0:0:1",
                "::", "fe80::/10", "198.51.100.0/24", "1:0:0:2::3", "2001:db8:0:1:1:1:1:1");
    }

    @Test
    void 重复的只留一条_写法不同但是同一个地址也算重复() {
        IpWhitelist list = IpWhitelist.parse(List.of("203.0.113.24", "203.0.113.24", "2001:db8::1",
                "2001:0db8:0:0:0:0:0:1", "::ffff:203.0.113.24"));
        assertThat(list.entries()).containsExactly("203.0.113.24", "2001:db8::1");
    }

    @Test
    void 单个地址和三十二位的网段是两条不同的写法_都留着() {
        assertThat(IpWhitelist.parse(List.of("10.1.1.1", "10.1.1.1/32")).entries())
                .containsExactly("10.1.1.1", "10.1.1.1/32");
    }

    @Test
    void 最多二十条_去重以后再数() {
        List<String> twenty = new ArrayList<>();
        for (int i = 1; i <= 20; i++) {
            twenty.add("203.0.113." + i);
        }
        assertThat(IpWhitelist.parse(twenty).size()).isEqualTo(IpWhitelist.MAX_ENTRIES);

        List<String> withDuplicate = new ArrayList<>(twenty);
        withDuplicate.add("203.0.113.1");
        assertThat(IpWhitelist.parse(withDuplicate).size()).isEqualTo(20);

        List<String> twentyOne = new ArrayList<>(twenty);
        twentyOne.add("203.0.113.21");
        assertThatThrownBy(() -> IpWhitelist.parse(twentyOne)).isInstanceOfSatisfying(BizException.class,
                e -> assertThat(e.errorCode()).isEqualTo(AccessErrorCode.ACCESS_WHITELIST_TOO_MANY));
    }

    @Test
    void 库里读回来的和存进去的一样() {
        List<String> stored = IpWhitelist.parse(List.of("203.0.113.24", "198.51.100.0/24", "2001:db8::/32")).entries();
        assertThat(IpWhitelist.ofStored(stored).entries()).isEqualTo(stored);
        assertThatThrownBy(() -> IpWhitelist.ofStored(List.of("不是地址"))).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void 匹配_单个地址只认它自己() {
        IpWhitelist list = IpWhitelist.parse(List.of("203.0.113.24", "2001:db8::1"));
        assertThat(list.contains("203.0.113.24")).isTrue();
        assertThat(list.contains(" 203.0.113.24 ")).isTrue();
        assertThat(list.contains("203.0.113.25")).isFalse();
        assertThat(list.contains("2001:db8::1")).isTrue();
        assertThat(list.contains("2001:DB8:0:0:0:0:0:1")).isTrue();
        assertThat(list.contains("2001:db8::2")).isFalse();
    }

    @Test
    void 匹配_网段认段里的每一个地址_段外的不认() {
        IpWhitelist list = IpWhitelist.parse(List.of("198.51.100.0/24", "10.8.0.0/13", "2001:db8:abcd::/48",
                "192.168.1.128/25"));
        assertThat(list.contains("198.51.100.0")).isTrue();
        assertThat(list.contains("198.51.100.255")).isTrue();
        assertThat(list.contains("198.51.101.0")).isFalse();
        assertThat(list.contains("198.51.99.255")).isFalse();
        // 前缀不落在整字节上的
        assertThat(list.contains("10.8.0.1")).isTrue();
        assertThat(list.contains("10.15.255.255")).isTrue();
        assertThat(list.contains("10.16.0.0")).isFalse();
        assertThat(list.contains("10.7.255.255")).isFalse();
        assertThat(list.contains("192.168.1.128")).isTrue();
        assertThat(list.contains("192.168.1.127")).isFalse();
        assertThat(list.contains("2001:db8:abcd:ffff::1")).isTrue();
        assertThat(list.contains("2001:db8:abce::1")).isFalse();
    }

    @Test
    void 匹配_IPv4和IPv6不混着认_映射成IPv6的IPv4按IPv4认() {
        IpWhitelist list = IpWhitelist.parse(List.of("203.0.113.0/24"));
        assertThat(list.contains("::ffff:203.0.113.9")).isTrue();
        assertThat(list.contains("::203.0.113.9")).isFalse();
        assertThat(IpWhitelist.parse(List.of("::/1")).contains("1.2.3.4")).isFalse();
    }

    @Test
    void 匹配_读不懂的来源地址一律不在名单里() {
        IpWhitelist list = IpWhitelist.parse(List.of("203.0.113.0/24"));
        assertThat(list.contains(null)).isFalse();
        assertThat(list.contains("")).isFalse();
        assertThat(list.contains("erp.example.com")).isFalse();
        assertThat(list.contains("203.0.113.9/32")).isFalse();
        assertThat(list.contains("203.0.113.9:443")).isFalse();
    }
}
