package com.sdp.common.id;

/**
 * 生成全局唯一的标识。实现是雪花算法，见 {@link SnowflakeIdGenerator}。
 *
 * <p>注意两点：
 * <ul>
 * <li>生成的值随时间递增。写入量大的表不要拿它当主键的第一列，也不要给它单独建索引，
 * 否则新数据都写在同一个存储节点上（docs/dev/architecture.md 第 3.3 节）。它排在企业标识和业务日期后面。</li>
 * <li>值会超过 2 的 53 次方，浏览器里的 JavaScript 数字装不下。返回给前端时要转成字符串。</li>
 * </ul>
 */
public interface IdGenerator {

    long nextId();
}
