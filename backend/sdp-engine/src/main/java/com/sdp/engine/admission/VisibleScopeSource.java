package com.sdp.engine.admission;

import java.util.Set;

/**
 * 可见范围从哪来（端口）：一个主体现在可以看哪些大类。范围取自厂家资格登记（AUTH-13、PV-118），
 * 集团取各成员企业资格大类的并集；实现由应用接上（上游查询服务里接的是资格模块的只读入口）。
 *
 * <p>引擎不依赖企业模块，所以在这里定接口。没有接实现的应用里用 {@link #NONE}：什么都看不到。
 *
 * <p>以后 T-M1-09 做完的“可见范围变更”、企业管理员按成员企业或账号把范围收窄（AUTH-13，推断 N-80），
 * 都接在这个接口的实现里：收窄只能让返回的集合变小。
 */
public interface VisibleScopeSource {

    /** 没有来源：一个大类都看不到。 */
    VisibleScopeSource NONE = subject -> Set.of();

    /**
     * 这个主体现在可见的大类的编码。没有有效资格的返回空集合。
     *
     * @param subject 取自登录态的主体；实现不得用别的来源（请求参数）替换它
     */
    Set<String> visibleCategoryCodes(QuerySubject subject);
}
