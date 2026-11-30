package com.sdp.params.disclosure;

/** 标准化深度的名称（需求 10.4）：L2 品名，L3 材质，L4 规格段，L5 单规格。 */
public final class DisclosureDepths {

    private DisclosureDepths() {
    }

    /** 深度的名称；不在 2 到 5 里的返回 null。 */
    public static String name(int depth) {
        return switch (depth) {
            case 2 -> "品名";
            case 3 -> "材质";
            case 4 -> "规格段";
            case 5 -> "单规格";
            default -> null;
        };
    }
}
