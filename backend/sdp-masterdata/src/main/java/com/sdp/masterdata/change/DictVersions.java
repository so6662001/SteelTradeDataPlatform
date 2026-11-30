package com.sdp.masterdata.change;

import java.util.List;
import java.util.Map;

/**
 * 字典版本号的只读入口，给字典接口与缓存（T-M1-06）用。配置了业务库的应用里自动有一个；
 * 业务后台以外的应用要真的去读，先给它的数据库账号 md_dict_version、md_dict_version_log 的表级只读授权。
 * 每次调用都查库（按主键取，一行或九行），不带缓存。
 */
public interface DictVersions {

    /** 这种字典现行的版本。 */
    DictVersion current(DictType type);

    /** 九种字典现行的版本。 */
    Map<DictType, DictVersion> all();

    /**
     * 调用方手里的版本号是不是已经旧了。字典接口的 sinceVersion：和现行的一样返回 false（不用下发），
     * 不一样——包括认不出来的写法——返回 true。
     */
    default boolean changedSince(DictType type, String sinceLabel) {
        return sinceLabel == null || !current(type).label().equals(sinceLabel.strip());
    }

    /** 这种字典的版本记录，从新到旧，最多 limit 条（1 到 200）。 */
    List<DictVersion> history(DictType type, int limit);
}
