package com.sdp.access.setting;

import com.sdp.access.AccessEnv;

/**
 * “上传设置查询”问价格上传的开关和范围用的小接口。价格上传在 T-M2-05 做，到时候由它提供实现；
 * 应用里没有别的实现时，自动配置给的是“都没有开启”（价格上传默认关闭，在 T-M2-05 做出来之前也没有地方能开）。
 */
@FunctionalInterface
public interface UploadSettingPriceLookup {

    UploadSettingPrice priceOf(long enterpriseId, AccessEnv env, String sourceSystem);
}
