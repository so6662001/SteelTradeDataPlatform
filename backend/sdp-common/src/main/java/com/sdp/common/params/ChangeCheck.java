package com.sdp.common.params;

import java.util.Optional;

/**
 * 检查一条变更和别的对象冲突不冲突时能看到的东西。提交和复核时各检查一次。
 */
public interface ChangeCheck {

    /** 正在检查的对象。 */
    String objectKey();

    /** 变更后的内容（整理过的写法）。 */
    String newValue();

    /** 同一类变更里另一个对象此刻生效的内容；没有生效过的，是这个对象的默认内容；都没有时为空。 */
    Optional<String> currentOf(String otherObjectKey);

    /** 同一类变更里另一个对象在途（待复核或待生效）的变更后的内容；没有在途的变更时为空。 */
    Optional<String> inFlightOf(String otherObjectKey);
}
