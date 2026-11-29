package com.sdp.params;

import com.sdp.common.params.EffectiveContent;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * “此刻生效的内容”的存取：一个对象一行。平台参数一张表（param_effective，别的应用的账号能读），
 * 规则型变更一张表（param_rule_effective，只有业务后台能读写）。实现在 persistence.biz 包里。
 */
public interface ParamEffectiveStore {

    Optional<EffectiveContent> find(String paramType, String objectKey);

    /** 一个变更类型下面全部对象此刻生效的内容。 */
    List<EffectiveContent> findAll(String paramType);

    /** 写入一个对象新生效的内容，原来有就盖掉。只在变更生效的事务里调用。 */
    void put(EffectiveContent content, LocalDateTime now);
}
