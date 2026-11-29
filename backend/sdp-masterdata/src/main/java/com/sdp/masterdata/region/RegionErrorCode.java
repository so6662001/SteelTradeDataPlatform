package com.sdp.masterdata.region;

import com.sdp.common.error.ErrorCode;

/**
 * 地区与标准仓库的错误码，占用 x6xx 子段里后两位 01 至 19（登记在 backend/README.md 的“地区与标准仓库”一节）。
 *
 * <p>提示会返回给调用方，不带内部细节。
 */
public enum RegionErrorCode implements ErrorCode {

    /** 用来比对的行政区划清单不合法：代码格式、层级、上级对不上，或者同一个代码出现了两次。 */
    REGION_SYNC_INVALID(2601, 400, "行政区划清单不合法"),

    REGION_NOT_FOUND(3601, 404, "行政区划代码不存在"),

    /** 新增仓库时选的所在地区不能用：没有选到地级、地级已经停用，或者区县不是所选地级的下级。 */
    REGION_NOT_USABLE(3602, 409, "所在地区不能用：要选到启用的地级，区县要是所选地级的下级"),

    /** 同一个地级市里，标准名称和别名归一以后不能重复。 */
    WAREHOUSE_NAME_CONFLICT(3603, 409, "同一个地级市里已经有同名的标准仓库或别名"),

    WAREHOUSE_NOT_FOUND(3604, 404, "标准仓库不存在"),

    /** 已合并是终态，不能再修改、启用、停用、合并。 */
    WAREHOUSE_MERGED(3605, 409, "仓库已经合并到别的仓库，不能再操作"),

    /** 跨市合并会改变历史数据的地区归属，不提供。 */
    WAREHOUSE_MERGE_CROSS_CITY(3606, 409, "只能合并同一个地级市里的仓库"),

    WAREHOUSE_MERGE_TARGET_UNAVAILABLE(3607, 409, "合并的目标要是另一个启用的仓库"),

    /** 带条件的更新没有改到行：读出来以后状态被别人改了。 */
    WAREHOUSE_STATE_CHANGED(3608, 409, "仓库的状态已经被别人改了，请刷新后再试"),

    /** 比对以后、生效之前，字典被别人同步过。 */
    REGION_SYNC_STALE(3609, 409, "行政区划已经被更新过，请重新比对"),

    REGION_SYNC_NO_CHANGE(3610, 409, "清单和字典一致，没有需要生效的变化");

    private final int code;
    private final int httpStatus;
    private final String message;

    RegionErrorCode(int code, int httpStatus, String message) {
        this.code = code;
        this.httpStatus = httpStatus;
        this.message = message;
    }

    @Override
    public int code() {
        return code;
    }

    @Override
    public int httpStatus() {
        return httpStatus;
    }

    @Override
    public String message() {
        return message;
    }
}
