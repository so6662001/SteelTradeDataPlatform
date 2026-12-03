package com.sdp.access.price;

import com.sdp.access.price.persistence.biz.JdbcPriceUploadStore;

/**
 * 只读的入口：一家企业现在的价格上传设置。给上传接口丢弃字段、给“上传设置查询”、给上架画像用。
 *
 * <p>只读设置表的一行（按企业标识的主键点查），不改任何东西，不看登录态，不留痕。
 * 企业标识由调用方给：页面接口从登录态取，网关从已经验过签的应用上取。
 */
public final class PriceUploadReader {

    private final JdbcPriceUploadStore settings;

    public PriceUploadReader(JdbcPriceUploadStore settings) {
        this.settings = settings;
    }

    /** 这家企业现在的设置；没有设置过的企业是关闭、范围不限、默认口径。 */
    public PriceUploadSetting settingOf(long enterpriseId) {
        return settings.find(enterpriseId).orElseGet(() -> PriceUploadSetting.initial(enterpriseId));
    }

    /** 这家企业现在开没开价格上传。 */
    public boolean enabled(long enterpriseId) {
        return settingOf(enterpriseId).status().enabled();
    }
}
