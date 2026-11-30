package com.sdp.params.disclosure;

import com.sdp.common.params.disclosure.CategoryDisclosureGranularity;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * 分品类披露粒度的两张表：现行的配置（disclosure_granularity，一个大类一行）和生效过的各个版本
 * （disclosure_granularity_version，只增不改）。实现在 persistence.biz 包里。
 */
public interface DisclosureGranularityStore {

    /** 全部大类现行的配置。 */
    List<CategoryDisclosureGranularity> findAll();

    /** 一个大类生效过的全部版本，新的在前；含起步值（版本号 0）。 */
    List<CategoryDisclosureGranularity> versions(String categoryCode);

    /** 一个大类的某一个版本。 */
    Optional<CategoryDisclosureGranularity> version(String categoryCode, int versionNo);

    /**
     * 记下新生效的一版：现行表换成这一版，版本表加一行。只在变更生效的事务里调用，和参数中心的写入一起成、一起不成。
     */
    void record(CategoryDisclosureGranularity version, LocalDateTime now);
}
