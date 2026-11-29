package com.sdp.masterdata.region;

/**
 * 一个行政区划代码（PRD 05 第 3 节的 REGION）。
 *
 * @param code          行政区划代码，6 位数字。定下来就不变
 * @param name          名称。直辖市下面地级这一层叫“市辖区”“县”
 * @param level         层级
 * @param parentCode    上级的代码；省级没有上级，为 null
 * @param status        启用或停用
 * @param successorCode 停用以后并入了哪个代码；没有或不知道时为 null
 */
public record Region(String code, String name, RegionLevel level, String parentCode, RegionStatus status,
                     String successorCode) {

    public Region {
        if (code == null || !code.matches("[0-9]{6}")) {
            throw new IllegalArgumentException("行政区划代码要是 6 位数字");
        }
        if (name == null || name.isBlank() || level == null || status == null) {
            throw new IllegalArgumentException("行政区划的名称、层级、状态不能为空");
        }
        if (parentCode != null && parentCode.isEmpty()) {
            parentCode = null;
        }
    }

    public boolean enabled() {
        return status == RegionStatus.ENABLED;
    }
}
