package com.sdp.access.price;

import java.time.LocalDateTime;

/**
 * 一家企业价格上传的设置（表 price_upload_setting 的一行）。没有行的企业用 {@link #initial}：关闭、范围不限、默认口径。
 *
 * @param termsConfirmedAt 最近一次开启时确认《价格数据授权条款》的时间；没有开启过为 null
 * @param openedAt         最近一次开启的时间；没有开启过为 null，关闭以后保留
 * @param openedByName     最近一次开启的操作人当时的姓名；没有登记姓名时为 null
 * @param closedAt         最近一次关闭的时间；开启着的时候为 null
 * @param version          版本号，从 1 起，每变更一次加 1；没有行时是 0
 */
public record PriceUploadSetting(long enterpriseId, PriceUploadStatus status, PriceScope scope,
                                 PriceDefaults defaults, LocalDateTime termsConfirmedAt, LocalDateTime openedAt,
                                 Long openedBy, String openedByName, LocalDateTime closedAt, long version,
                                 LocalDateTime createdAt, LocalDateTime updatedAt) {

    /** 没有设置过的企业：关闭（默认关闭，US-D14 第 1 条）。 */
    public static PriceUploadSetting initial(long enterpriseId) {
        return new PriceUploadSetting(enterpriseId, PriceUploadStateMachine.INITIAL, PriceScope.UNRESTRICTED,
                PriceDefaults.INITIAL, null, null, null, null, null, 0L, null, null);
    }

    /** 表里有没有这家企业的行。 */
    public boolean stored() {
        return version > 0;
    }
}
