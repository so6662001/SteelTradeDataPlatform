package com.sdp.common.params;

import java.util.Optional;

/**
 * 读规则型变更（带动奖励规则、商品价格、规模档这类）此刻生效的内容。平台参数用 {@link ParamReader}。
 *
 * <p>只有业务后台和聚合服务有这个组件：规则的内容不授权给别的应用的数据库账号。
 * 读到的只有已生效的版本；不走缓存，每次按主键读一行。读不到库时异常原样抛出，不返回旧内容。
 */
public interface EffectiveContentReader {

    /** 这个对象此刻生效的版本；从来没有生效过时为空（要不要用默认内容由调用的一方按自己那类规则决定）。 */
    Optional<EffectiveContent> current(String paramType, String objectKey);
}
