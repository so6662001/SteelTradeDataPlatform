package com.sdp.enterprise.listing;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * 画像里的代理品牌问谁：品牌存不存在、启用没有、叫什么。
 *
 * <p>品牌字典是主数据的事（T-M1-03 材质、生产厂家与品牌），企业模块不依赖主数据模块，所以定义成这个小接口，
 * 应用里登记一个问品牌字典的实现。没有登记时用 {@link #NONE}：没有可选的品牌，画像里也就不能选代理品牌（可以不选）。
 */
public interface ListingBrandLookup {

    /**
     * @param brandCode 品牌的编码
     * @param name      名称
     * @param enabled   启用没有
     */
    record BrandFacts(String brandCode, String name, boolean enabled) {
    }

    /** 品牌字典还没有接上：没有可选的品牌。 */
    ListingBrandLookup NONE = new ListingBrandLookup() {
        @Override
        public Map<String, BrandFacts> lookup(Collection<String> brandCodes) {
            return Map.of();
        }

        @Override
        public List<BrandFacts> options() {
            return List.of();
        }
    };

    /** 一次取多个；不存在的不在结果里。 */
    Map<String, BrandFacts> lookup(Collection<String> brandCodes);

    /** 可以选的品牌（启用的）。 */
    List<BrandFacts> options();
}
