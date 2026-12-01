/**
 * 合并、上卷与补充屏蔽（PRD 08 第 3 节、第 1.1 节第 8、9、9a、11 步、第 1.7 节）：样本不足的格子怎么并进
 * “其他（合并披露）”、什么时候整组上卷、上下级地区之间和各个时间点之间怎么追加隐藏。
 *
 * <p>全部是纯函数：不连数据库、不读参数中心，模板的路径、成员的树、地区的上下级、门槛都由调用方传进来。
 * 判定只用 {@link com.sdp.disclosure.DisclosureKernel}：合并、上卷出来的格子一律用
 * {@link com.sdp.disclosure.CellContributions#combine} 得到贡献以后重新聚合和判定，地区方向的差值用
 * {@link com.sdp.disclosure.CellContributions#minus}；这里没有自己的门槛，也不放宽任何门槛。
 *
 * <p>入口：{@link com.sdp.disclosure.rollup.TreeRollup}（一个范围里的一棵树）、
 * {@link com.sdp.disclosure.rollup.RegionalRollup}（上下级地区）、
 * {@link com.sdp.disclosure.rollup.PeriodRollup}（时间序列和跨周期的范围）、
 * {@link com.sdp.disclosure.rollup.SiblingGroup}（一组同父成员，品名一级的地区行也用它）。
 * 用法见 {@code backend/README.md} 的“合并、上卷与补充屏蔽”一节。
 */
package com.sdp.disclosure.rollup;
