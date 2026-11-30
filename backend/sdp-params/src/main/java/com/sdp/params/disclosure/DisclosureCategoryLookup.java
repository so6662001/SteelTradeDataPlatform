package com.sdp.params.disclosure;

import java.util.List;
import java.util.Optional;

/**
 * 披露粒度问“有哪些大类、启用没有、标准化深度到哪一级”的小接口。参数中心不依赖主数据模块，
 * 所以由应用里的适配器接到主数据的品类树（业务后台里是 com.sdp.app.biz.disclosure 包里的那个）。
 * 每次调用都要是现查的结果，不要带缓存：提交和复核时拿它判断大类停用没有、规格层级超没超出标准化深度。
 */
public interface DisclosureCategoryLookup {

    /** 一个大类；不存在时为空。停用的也查得到。 */
    Optional<DisclosureCategory> find(String categoryCode);

    /** 全部大类，按品类树的顺序，停用的也在里面。 */
    List<DisclosureCategory> all();
}
