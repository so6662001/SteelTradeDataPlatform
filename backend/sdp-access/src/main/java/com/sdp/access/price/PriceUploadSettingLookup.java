package com.sdp.access.price;

import com.sdp.access.AccessEnv;
import com.sdp.access.setting.UploadSettingPrice;
import com.sdp.access.setting.UploadSettingPriceLookup;

/**
 * “上传设置查询”（开放接口 GET /openapi/v1/settings 和下游经销端的上传设置页）里价格上传那一块的真实现，
 * 替换掉 T-M2-03 留的“都没有开启”。
 *
 * <p>价格上传是企业一级的设置，不分环境、不分来源系统：一家企业的每个来源系统、沙箱和生产看到的都一样。
 * 没开时范围和口径都不给（原型 downstream/api-docs.html 的 priceUpload）。
 */
public final class PriceUploadSettingLookup implements UploadSettingPriceLookup {

    private final PriceUploadReader reader;

    public PriceUploadSettingLookup(PriceUploadReader reader) {
        this.reader = reader;
    }

    @Override
    public UploadSettingPrice priceOf(long enterpriseId, AccessEnv env, String sourceSystem) {
        PriceUploadSetting setting = reader.settingOf(enterpriseId);
        if (!setting.status().enabled()) {
            return UploadSettingPrice.OFF;
        }
        PriceScope scope = setting.scope();
        PriceDefaults defaults = setting.defaults();
        return new UploadSettingPrice(true,
                new UploadSettingPrice.Scope(scope.categories(), scope.products(), scope.mills(), scope.warehouses()),
                new UploadSettingPrice.Defaults(defaults.taxIncluded(), defaults.term().name(),
                        defaults.weightMode().wire()));
    }
}
