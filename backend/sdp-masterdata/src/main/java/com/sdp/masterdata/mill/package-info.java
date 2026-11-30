/**
 * 生产厂家与品牌（T-M1-03，MD-31）：生产厂家的标准名，品牌和它所属的生产厂家、适用的大类、别名、登记在哪家企业名下。
 * 数据维度叫“生产厂家”（需求 V0.13 起），代码里的标识符沿用 mill。
 *
 * <p>给别的模块用的入口：
 * <ul>
 *   <li>{@link com.sdp.masterdata.mill.BrandDictionary}：只读的查询入口，配置了业务库的应用里自动有。
 *       上报的生产厂家或品牌写法在一个大类里归到哪个品牌；一个品牌在一个大类里是不是某个购买主体的本厂品牌；
 *       一页一页读出品牌；</li>
 *   <li>{@link com.sdp.masterdata.mill.MillChangeService}：生产厂家和品牌的改动（包括品牌和企业的关联），
 *       只有“校验”和“生效”两个模块内的入口，由主数据变更流程（T-M1-05）调；</li>
 *   <li>{@link com.sdp.masterdata.mill.QualifiedCategoryLookup}：一家企业现在有效的厂家资格覆盖哪些大类，
 *       由厂家资格（T-M1-08）来回答；它接进来以前默认谁都没有资格；</li>
 *   <li>{@link com.sdp.masterdata.mill.MillEvent}：变更生效以后发的领域事件。</li>
 * </ul>
 * 说明见 backend/README.md“材质、生产厂家与品牌”。
 */
package com.sdp.masterdata.mill;
