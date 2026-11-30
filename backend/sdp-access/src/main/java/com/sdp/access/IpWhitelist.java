package com.sdp.access;

import com.sdp.common.error.BizException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * IP 白名单（US-D05 第 4 条，原型 downstream/api-access.html 的“IP 白名单”弹窗）：一条是一个地址或一个网段，
 * IPv4、IPv6 都可以，最多 {@link #MAX_ENTRIES} 条。
 *
 * <p>地址自己解析，不用 InetAddress：它遇到不是地址的字符串会去查域名。写法从严〔自行决定〕：
 * <ul>
 *   <li>IPv4 是四段十进制数，每段 0 到 255，不许有多余的前导零（010 有人当八进制读）；</li>
 *   <li>IPv6 是八组十六进制数，可以用一次 :: 省略连续的零，最后可以带一个 IPv4（::ffff:1.2.3.4）；不收带 % 的区域标识；</li>
 *   <li>网段写成“地址/前缀长度”，主机位必须全是零（58.210.36.18/24 报错，不替人改成 58.210.36.0/24：
 *       多半是写错了，照着放行会多放一段地址）；前缀长度不能是 0（等于谁都放行，和开白名单矛盾）；</li>
 *   <li>存规范写法：IPv4 原样，IPv6 小写并按 RFC 5952 压缩，映射成 IPv6 的 IPv4（::ffff:a.b.c.d）还原成 IPv4；重复的只留一条。</li>
 * </ul>
 */
public final class IpWhitelist {

    public static final int MAX_ENTRIES = 20;

    private static final int MAX_ENTRY_LENGTH = 64;

    private final List<Entry> entries;

    private IpWhitelist(List<Entry> entries) {
        this.entries = List.copyOf(entries);
    }

    /**
     * 校验并整理一份白名单。有一条不合规范报 3850，超过条数报 3851。
     *
     * @param raw 每条一个地址或网段，前后的空白不算；null 当作没有
     */
    public static IpWhitelist parse(List<String> raw) {
        Set<Entry> seen = new LinkedHashSet<>();
        for (String text : raw == null ? List.<String>of() : raw) {
            Entry entry = parseEntry(text);
            if (entry == null) {
                throw new BizException(AccessErrorCode.ACCESS_WHITELIST_INVALID);
            }
            seen.add(entry);
        }
        if (seen.size() > MAX_ENTRIES) {
            throw new BizException(AccessErrorCode.ACCESS_WHITELIST_TOO_MANY);
        }
        return new IpWhitelist(new ArrayList<>(seen));
    }

    /** 从库里存的规范写法读回来。库里的内容都是校验过的，读不懂说明数据坏了。 */
    public static IpWhitelist ofStored(List<String> stored) {
        List<Entry> entries = new ArrayList<>();
        for (String text : stored) {
            Entry entry = parseEntry(text);
            if (entry == null) {
                throw new IllegalStateException("库里的白名单有读不懂的条目");
            }
            entries.add(entry);
        }
        return new IpWhitelist(entries);
    }

    /** 一条写得对不对。 */
    public static boolean valid(String text) {
        return parseEntry(text) != null;
    }

    public boolean isEmpty() {
        return entries.isEmpty();
    }

    public int size() {
        return entries.size();
    }

    /** 规范写法，照填写的先后。 */
    public List<String> entries() {
        return entries.stream().map(Entry::text).toList();
    }

    /**
     * 这个来源地址在不在名单里。给网关用：地址是连接的对端地址（不是域名）。读不懂的地址一律算不在。
     */
    public boolean contains(String remoteAddress) {
        byte[] address = parseAddress(remoteAddress == null ? "" : remoteAddress.trim());
        if (address == null) {
            return false;
        }
        for (Entry entry : entries) {
            if (entry.covers(address)) {
                return true;
            }
        }
        return false;
    }

    /** 一条：地址的字节（4 个或 16 个）和前缀长度。 */
    private record Entry(byte[] address, int prefix, boolean cidr) {

        boolean covers(byte[] other) {
            if (other.length != address.length) {
                return false;
            }
            int fullBytes = prefix / 8;
            for (int i = 0; i < fullBytes; i++) {
                if (other[i] != address[i]) {
                    return false;
                }
            }
            int rest = prefix % 8;
            if (rest == 0) {
                return true;
            }
            int mask = 0xFF << (8 - rest) & 0xFF;
            return (other[fullBytes] & mask) == (address[fullBytes] & mask);
        }

        String text() {
            String base = address.length == 4 ? formatV4(address) : formatV6(address);
            return cidr ? base + "/" + prefix : base;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Entry other && prefix == other.prefix && cidr == other.cidr
                    && Arrays.equals(address, other.address);
        }

        @Override
        public int hashCode() {
            return Arrays.hashCode(address) * 31 + prefix * 2 + (cidr ? 1 : 0);
        }
    }

    private static Entry parseEntry(String raw) {
        if (raw == null) {
            return null;
        }
        String text = raw.trim();
        if (text.isEmpty() || text.length() > MAX_ENTRY_LENGTH) {
            return null;
        }
        int slash = text.indexOf('/');
        if (slash < 0) {
            byte[] address = parseAddress(text);
            return address == null ? null : new Entry(address, address.length * 8, false);
        }
        byte[] address = parseAddress(text.substring(0, slash));
        Integer prefix = parseDecimal(text.substring(slash + 1), 3);
        if (address == null || prefix == null || prefix < 1 || prefix > address.length * 8) {
            return null;
        }
        // 主机位必须全是零
        for (int bit = prefix; bit < address.length * 8; bit++) {
            if ((address[bit / 8] >> (7 - bit % 8) & 1) != 0) {
                return null;
            }
        }
        return new Entry(address, prefix, true);
    }

    /** 解析一个地址。IPv4 得到 4 个字节，IPv6 得到 16 个字节（映射成 IPv6 的 IPv4 还原成 4 个字节）；不是地址返回 null。 */
    private static byte[] parseAddress(String text) {
        if (text.indexOf(':') < 0) {
            return parseV4(text);
        }
        byte[] v6 = parseV6(text);
        if (v6 == null) {
            return null;
        }
        boolean mapped = v6[10] == (byte) 0xFF && v6[11] == (byte) 0xFF;
        for (int i = 0; i < 10 && mapped; i++) {
            mapped = v6[i] == 0;
        }
        return mapped ? Arrays.copyOfRange(v6, 12, 16) : v6;
    }

    private static byte[] parseV4(String text) {
        String[] parts = text.split("\\.", -1);
        if (parts.length != 4) {
            return null;
        }
        byte[] address = new byte[4];
        for (int i = 0; i < 4; i++) {
            Integer value = parseDecimal(parts[i], 3);
            if (value == null || value > 255) {
                return null;
            }
            address[i] = (byte) value.intValue();
        }
        return address;
    }

    /** 只有数字、不超过 maxDigits 位、没有多余前导零的十进制数；不是返回 null。 */
    private static Integer parseDecimal(String text, int maxDigits) {
        if (text.isEmpty() || text.length() > maxDigits || text.length() > 1 && text.charAt(0) == '0') {
            return null;
        }
        int value = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c < '0' || c > '9') {
                return null;
            }
            value = value * 10 + (c - '0');
        }
        return value;
    }

    private static byte[] parseV6(String text) {
        int doubleColon = text.indexOf("::");
        if (doubleColon >= 0 && text.indexOf("::", doubleColon + 1) >= 0) {
            return null;
        }
        List<Integer> head;
        List<Integer> tail;
        if (doubleColon < 0) {
            head = parseGroups(text, true);
            tail = List.of();
            if (head == null || head.size() != 8) {
                return null;
            }
        } else {
            head = parseGroups(text.substring(0, doubleColon), false);
            tail = parseGroups(text.substring(doubleColon + 2), true);
            // :: 至少代表一组零
            if (head == null || tail == null || head.size() + tail.size() > 7) {
                return null;
            }
        }
        byte[] address = new byte[16];
        for (int i = 0; i < head.size(); i++) {
            address[i * 2] = (byte) (head.get(i) >> 8);
            address[i * 2 + 1] = (byte) (int) head.get(i);
        }
        int offset = 8 - tail.size();
        for (int i = 0; i < tail.size(); i++) {
            address[(offset + i) * 2] = (byte) (tail.get(i) >> 8);
            address[(offset + i) * 2 + 1] = (byte) (int) tail.get(i);
        }
        return address;
    }

    /**
     * 冒号隔开的若干组十六进制数。空串是零组；写得不对返回 null。
     *
     * @param v4Tail 最后一组可不可以是一个 IPv4（算两组）。只有整个地址的最后一段可以
     */
    private static List<Integer> parseGroups(String text, boolean v4Tail) {
        List<Integer> groups = new ArrayList<>();
        if (text.isEmpty()) {
            return groups;
        }
        String[] parts = text.split(":", -1);
        for (int i = 0; i < parts.length; i++) {
            String part = parts[i];
            if (v4Tail && i == parts.length - 1 && part.indexOf('.') >= 0) {
                byte[] v4 = parseV4(part);
                if (v4 == null) {
                    return null;
                }
                groups.add((v4[0] & 0xFF) << 8 | v4[1] & 0xFF);
                groups.add((v4[2] & 0xFF) << 8 | v4[3] & 0xFF);
                continue;
            }
            if (part.isEmpty() || part.length() > 4) {
                return null;
            }
            int value = 0;
            for (int k = 0; k < part.length(); k++) {
                int digit = Character.digit(part.charAt(k), 16);
                if (digit < 0 || part.charAt(k) > 'f') {
                    return null;
                }
                value = value << 4 | digit;
            }
            groups.add(value);
        }
        return groups.size() > 8 ? null : groups;
    }

    private static String formatV4(byte[] address) {
        return (address[0] & 0xFF) + "." + (address[1] & 0xFF) + "." + (address[2] & 0xFF) + "." + (address[3] & 0xFF);
    }

    /** RFC 5952：小写，每组去掉前导零，最长的一串连续的零（至少两组）写成 ::，一样长取靠前的。 */
    private static String formatV6(byte[] address) {
        int[] groups = new int[8];
        for (int i = 0; i < 8; i++) {
            groups[i] = (address[i * 2] & 0xFF) << 8 | address[i * 2 + 1] & 0xFF;
        }
        int bestStart = -1;
        int bestLength = 1;
        for (int i = 0; i < 8; ) {
            if (groups[i] != 0) {
                i++;
                continue;
            }
            int end = i;
            while (end < 8 && groups[end] == 0) {
                end++;
            }
            if (end - i > bestLength) {
                bestStart = i;
                bestLength = end - i;
            }
            i = end;
        }
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < 8; ) {
            if (i == bestStart) {
                out.append("::");
                i += bestLength;
                continue;
            }
            if (out.length() > 0 && out.charAt(out.length() - 1) != ':') {
                out.append(':');
            }
            out.append(Integer.toHexString(groups[i]).toLowerCase(Locale.ROOT));
            i++;
        }
        return out.toString();
    }
}
