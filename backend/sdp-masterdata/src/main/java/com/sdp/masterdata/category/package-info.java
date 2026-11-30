/**
 * 品类树、品名与计量（T-M1-01）：大类、标准品名、每个大类的“其他品名”归口，品名归哪个统计维度模板、
 * 按吨位还是按数量、标准数量单位、标准化深度，品名与材质的兼容性规则。
 *
 * <p>给别的模块用的入口：
 * <ul>
 *   <li>{@link com.sdp.masterdata.category.CategoryDirectory}：只读的查询入口，配置了业务库的应用里自动有。
 *       按大类编码回答“存在不存在、启用没有、在不在受理范围内、是不是钢材”，一次读出整棵品类树，
 *       品名的模板和计量，上传的数量单位能不能换算，品名和材质合不合法；</li>
 *   <li>{@link com.sdp.masterdata.category.CategoryChangeService}：品类树的改动。PRD 要求品类树的每一种改动都走
 *       主数据变更流程（SM-25：提交、另一人复核、到生效日期生效，T-M1-05），所以这里没有“直接改直接生效”的页面接口，
 *       只有“校验”和“生效”两个模块内的入口，由变更流程在该校验、该生效的时候调；</li>
 *   <li>{@link com.sdp.masterdata.category.CategoryEvent}：变更生效以后发的领域事件；</li>
 *   <li>{@link com.sdp.masterdata.category.MaterialGradeLookup}：兼容性规则里的材质牌号存在不存在，
 *       由材质字典（T-M1-03）来回答。</li>
 * </ul>
 * 说明见 backend/README.md“品类树、品名与计量”。
 */
package com.sdp.masterdata.category;
