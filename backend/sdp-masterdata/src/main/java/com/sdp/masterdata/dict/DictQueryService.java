package com.sdp.masterdata.dict;

import com.sdp.common.error.BizException;
import com.sdp.masterdata.change.DictType;
import java.util.List;

/**
 * 面向 ERP 的字典查询（MD-08、SQ-16、US-D09 第 7 条），带版本号。这是模块里的服务，开放接入网关把
 * {@code GET /openapi/v1/dicts/{type}}（包括 {@code /dicts/bands}）接到这里；上传校验用它判断分段字典版本失效没有。
 *
 * <p>入参都明确传进来，不读登录态。内容来自 {@link DictCache}，所以连着查不会每次读库。
 */
public class DictQueryService {

    private final DictCache cache;

    public DictQueryService(DictCache cache) {
        this.cache = cache;
    }

    /**
     * 查一种字典。
     *
     * @param typeCode     地址里的字典类型，例如 category、bands；不认识的抛 {@link DictErrorCode#DICT_TYPE_INVALID}
     * @param sinceVersion ERP 本地已有的版本号；没有带时为 null。和现行的一样就不返回条目
     */
    public DictResult query(DictCaller caller, String typeCode, String sinceVersion) {
        DictType type = typeCode == null ? null : DictType.ofCode(typeCode).orElse(null);
        if (type == null) {
            throw new BizException(DictErrorCode.DICT_TYPE_INVALID);
        }
        return query(caller, type, sinceVersion);
    }

    public DictResult query(DictCaller caller, DictType type, String sinceVersion) {
        if (caller == null) {
            throw new BizException(DictErrorCode.DICT_CALLER_INVALID);
        }
        if (sinceVersion != null) {
            DictVersionRule.requireWellFormed(sinceVersion);
        }
        DictContent content = cache.get(type);
        boolean changed = !content.version().equals(sinceVersion);
        return new DictResult(type.code(), content.version(), changed, changed ? content.items() : List.of());
    }

    /** 这种字典现行的版本号（给 ERP 看的写法）。 */
    public String currentVersion(DictType type) {
        return cache.get(type).version();
    }

    /**
     * 归段后上传所用的分段字典版本还有效没有（DQ-20）。只有和现行的版本一样才有效：原型对 3007 的处理办法是
     * “重新拉取 GET /dicts/bands 后重传”，重新拉到的就是现行的这一版。
     */
    public BandVersionCheck checkBandVersion(String bandDictVersion) {
        DictVersionRule.requireWellFormed(bandDictVersion);
        String current = currentVersion(DictType.BANDS);
        return new BandVersionCheck(current.equals(bandDictVersion), current);
    }

    /** 同 {@link #checkBandVersion}，失效了就抛 {@link DictErrorCode#BAND_VERSION_EXPIRED}。 */
    public void requireBandVersion(String bandDictVersion) {
        if (!checkBandVersion(bandDictVersion).valid()) {
            throw new BizException(DictErrorCode.BAND_VERSION_EXPIRED);
        }
    }
}
