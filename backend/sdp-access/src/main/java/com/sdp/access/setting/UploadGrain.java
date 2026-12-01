package com.sdp.access.setting;

/**
 * 上传粒度（US-D08）：一个来源系统是按单据行上传，还是按日汇总上传。
 *
 * <p>编码和开放接口“上传设置查询”返回的 grain 一样（原型 downstream/api-docs.html）。
 * 粒度不对上游展示，也不是上游的维度或筛选条件（PV-60）。
 */
public enum UploadGrain {

    LINE("行级模式"),
    DAILY_SUMMARY("日汇总模式");

    /** 没有切换过的来源系统用的粒度（原型 downstream/api-access.html：新来源系统默认行级模式）。 */
    public static final UploadGrain INITIAL = LINE;

    private final String label;

    UploadGrain(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
