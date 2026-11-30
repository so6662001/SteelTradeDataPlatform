package com.sdp.params.disclosure;

/**
 * 披露粒度要知道的一个大类的情况。
 *
 * @param code    大类编码
 * @param name    名称
 * @param enabled 启用没有
 * @param depth   当前的标准化深度（启用的品名里最低的那个，2 到 5）；大类下面没有启用的品名时为 null
 */
public record DisclosureCategory(String code, String name, boolean enabled, Integer depth) {

    /** 规格层级最深能配到多少：没有启用的品名时只能到品名。 */
    public int maxSpecDepth() {
        return depth == null ? 2 : depth;
    }
}
