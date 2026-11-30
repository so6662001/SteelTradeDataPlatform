package com.sdp.enterprise.listing;

import java.util.Optional;

/**
 * 画像里的“是否提供价格数据”从哪里来：它跟着企业的价格上传开关走，不由企业在画像里填（DN-03）。
 *
 * <p>价格上传开关是上传设置的事（M2 的粒度与价格设置），那边做完以后在应用里登记一个实现。
 * 没有登记时用 {@link #UNKNOWN}：不知道，画像里这一项空着。
 */
public interface PriceUploadLookup {

    PriceUploadLookup UNKNOWN = enterpriseId -> Optional.empty();

    /** 这家企业现在上不上传价格；不知道时为空。 */
    Optional<Boolean> providesPrice(long enterpriseId);
}
