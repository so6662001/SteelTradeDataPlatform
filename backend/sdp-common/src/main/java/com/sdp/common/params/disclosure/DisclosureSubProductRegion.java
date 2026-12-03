package com.sdp.common.params.disclosure;

/**
 * 品名以下的层级（材质、规格、规格段、壁厚、厚度、宽度和实际取值）可组合的地区粒度。从细到粗。
 *
 * <p>只能是全国（需求文档 21.21，PV-61、PV-112 的 V0.21 修订，业务方 2026-12-01 14:39 UTC 确认）：
 * 品名以下的数只出全国的，分省、分市只出到品名。{@link #CITY}、{@link #PROVINCE} 留着只是为了读得懂这条规则以前
 * 写下的历史版本和变更单（历史不改）；它们不在选项里，提交带着它们的变更一律拒绝，读取入口给出的“实际执行的”
 * 永远是 {@link #NATIONAL}。
 *
 * <p>以后放开分省、分市是放宽：要整张表联立检查做完、反推测试通过、业务方再次确认，另排任务改代码。
 * 这里没有、也不要加“改一个配置就能放开”的开关。销售大区不在这一项里，它只出到品名是定稿。
 */
public enum DisclosureSubProductRegion {

    /** 只出现在 2026-12 以前的历史版本里。 */
    CITY("地级市"),
    /** 只出现在 2026-12 以前的历史版本里。 */
    PROVINCE("省"),
    NATIONAL("全国");

    private final String label;

    DisclosureSubProductRegion(String label) {
        this.label = label;
    }

    /** 给人看的名称。 */
    public String label() {
        return label;
    }

    /** 能不能出现在新提交的配置里。只有全国能。 */
    public boolean selectable() {
        return this == NATIONAL;
    }

    /** 比 other 更细。 */
    public boolean finerThan(DisclosureSubProductRegion other) {
        return ordinal() < other.ordinal();
    }
}
