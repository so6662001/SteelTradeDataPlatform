/**
 * 材质牌号与别名（T-M1-03）：标准牌号、钢种和各标准的对照牌号、别名，上报的材质写法归到哪个标准牌号。
 *
 * <p>给别的模块用的入口：
 * <ul>
 *   <li>{@link com.sdp.masterdata.material.MaterialDictionary}：只读的查询入口，配置了业务库的应用里自动有。
 *       上报的写法（标准牌号或别名）归到哪个牌号、按标准牌号取、一页一页读出全部牌号和别名；
 *       它的实现同时回答品类树的 {@code MaterialGradeLookup}（兼容性规则里的牌号存在不存在）；</li>
 *   <li>{@link com.sdp.masterdata.material.MaterialChangeService}：牌号和别名的改动，只有“校验”和“生效”两个模块内的入口，
 *       由主数据变更流程（T-M1-05）调，没有“直接改直接生效”的页面接口；</li>
 *   <li>{@link com.sdp.masterdata.material.MaterialEvent}：变更生效以后发的领域事件。</li>
 * </ul>
 * 错误码、变更依据、变更日志和写法归一（{@link com.sdp.masterdata.material.MatchText}）和生产厂家与品牌
 * （{@code com.sdp.masterdata.mill}）共用。说明见 backend/README.md“材质、生产厂家与品牌”。
 */
package com.sdp.masterdata.material;
