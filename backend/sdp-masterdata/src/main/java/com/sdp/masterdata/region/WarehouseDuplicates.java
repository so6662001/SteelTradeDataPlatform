package com.sdp.masterdata.region;

import java.util.List;
import java.util.Optional;

/**
 * 疑似重复的判断〔自行决定〕：同一个地级市里，两个启用的仓库归一以后的地址一个是另一个的开头
 * （包括完全一样），而且较短的那个至少有 {@value #MIN_ADDRESS_LENGTH} 个字符，就算疑似重复。
 *
 * <p>原型的例子：“相城区望亭镇迎湖路 88 号”和“相城区望亭镇迎湖路 88 号东门”。地址太短（只写到区、镇）不算，
 * 免得同一个镇上的仓库互相标成重复。只是提示，不拦新增；是不是真的重复由主数据管理员判断，重复的走合并。
 */
public final class WarehouseDuplicates {

    static final int MIN_ADDRESS_LENGTH = 8;

    private WarehouseDuplicates() {
    }

    /** 同市里一个启用的仓库：标识和归一以后的地址。 */
    public record Candidate(long warehouseId, String addressNorm) {
    }

    /**
     * 在同市启用的仓库里找一个地址基本一样的。
     *
     * @param selfId      自己的标识，不和自己比
     * @param addressNorm 自己归一以后的地址
     * @param sameCity    同市启用的仓库
     * @return 疑似重复的那个仓库的标识；有几个时取标识最小的（最早建的）
     */
    public static Optional<Long> find(long selfId, String addressNorm, List<Candidate> sameCity) {
        if (addressNorm == null || addressNorm.length() < MIN_ADDRESS_LENGTH) {
            return Optional.empty();
        }
        return sameCity.stream()
                .filter(other -> other.warehouseId() != selfId && similar(addressNorm, other.addressNorm()))
                .map(Candidate::warehouseId).min(Long::compare);
    }

    static boolean similar(String a, String b) {
        if (a == null || b == null) {
            return false;
        }
        String shorter = a.length() <= b.length() ? a : b;
        String longer = a.length() <= b.length() ? b : a;
        return shorter.length() >= MIN_ADDRESS_LENGTH && longer.startsWith(shorter);
    }
}
