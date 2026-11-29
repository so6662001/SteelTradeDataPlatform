package com.sdp.common.params;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * 查一个对象的历史版本。生效过的版本不会再变，所以按“当时生效的规则”重算历史考核期、
 * 在结果里记下用的是哪一版（BL-24、OP-21）都靠它。平台参数和规则型变更都能查。
 *
 * <p>只有业务后台有这个组件（历史版本在变更单表里，不授权给别的应用的数据库账号）。
 */
public interface ParamHistory {

    /** 这个对象生效过的全部版本，新的在前。 */
    List<EffectiveContent> versions(String paramType, String objectKey);

    /** 某一时刻生效的是哪个版本；那时还没有生效过任何版本时为空。 */
    Optional<EffectiveContent> versionAt(String paramType, String objectKey, LocalDateTime at);
}
