package com.sdp.access.price;

import java.util.Collection;
import java.util.Set;

/**
 * 核对价格上传范围里的大类、品牌在主数据里有没有。
 *
 * <p>品类树、品牌字典在主数据的模块里，sdp-access 不能引用它，所以定一个小接口，适配器放在应用里。
 * 应用里没有别的实现时，自动配置给的是“都认”（只查写法）。品名、仓库不经过这里：下游业务服务读不到品名表，
 * 仓库是 ERP 自己的编码，平台没有清单，这两个维度只查写法和个数。
 */
@FunctionalInterface
public interface PriceScopeCatalog {

    /** 要核对的维度。 */
    enum Dimension {
        /** 大类：要是品类树里启用的、按吨位统计的钢材大类。 */
        CATEGORY,
        /** 品牌：要是品牌字典里启用的品牌，不能是“无品牌”这样的标准值。 */
        MILL
    }

    /** 都认。 */
    PriceScopeCatalog ACCEPT_ALL = (dimension, values) -> Set.of();

    /**
     * @param values 要核对的编码（已经去重）
     * @return 其中不认的那些；都认时为空
     */
    Set<String> unknown(Dimension dimension, Collection<String> values);
}
