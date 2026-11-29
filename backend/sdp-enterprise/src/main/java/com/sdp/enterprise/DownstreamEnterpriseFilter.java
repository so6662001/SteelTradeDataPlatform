package com.sdp.enterprise;

import com.sdp.enterprise.status.SectorStatus;

/**
 * 下游企业列表的筛选条件，哪一项是 null 就是不筛这一项。
 *
 * @param keyword 全是数字时按企业标识精确找；否则按企业名称的开头找
 * @param status  板块状态
 * @param source  入驻来源
 */
public record DownstreamEnterpriseFilter(String keyword, SectorStatus status, EnterpriseSource source) {

    /** 关键字最长多少个字符（企业名称的列宽是 128）。 */
    public static final int MAX_KEYWORD_LENGTH = 64;

    public static final DownstreamEnterpriseFilter NONE = new DownstreamEnterpriseFilter(null, null, null);

    public DownstreamEnterpriseFilter {
        keyword = keyword == null || keyword.isBlank() ? null : keyword.trim();
        if (keyword != null && keyword.length() > MAX_KEYWORD_LENGTH) {
            throw new IllegalArgumentException("关键字最长 " + MAX_KEYWORD_LENGTH + " 个字符");
        }
    }

    /** 关键字是不是企业标识（全是数字，长度在 long 的范围里）。 */
    public boolean keywordIsEnterpriseId() {
        return keyword != null && keyword.length() <= 18 && keyword.chars().allMatch(c -> c >= '0' && c <= '9');
    }

    boolean matches(DownstreamEnterprise enterprise) {
        return (status == null || enterprise.status().status() == status)
                && (source == null || enterprise.profile().source() == source);
    }
}
