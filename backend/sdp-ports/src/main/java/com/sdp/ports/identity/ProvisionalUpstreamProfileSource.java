package com.sdp.ports.identity;

import java.util.Optional;

/**
 * 【临时】上游企业的资格状态、有没有钢材资格、价格闸口是否开启，从哪里来。
 *
 * <p>这三项是本板块自己的业务数据，不是货袋子的；正式的来源是厂家资格的表（T-M1-08）和价格闸口的表
 * （T-M4-08、T-M4-16）。那些表建出来之前，只有本地替身按种子账号给出固定的值，让前端能把上游各种状态的页面走通。
 * 真的货袋子适配实现<b>不要</b>实现这个接口；业务表建出来以后，这个接口连同替身里的这部分一起删掉。
 */
public interface ProvisionalUpstreamProfileSource {

    /** 这家企业的三项状态；不是上游企业、或不认识这家企业时为空。 */
    Optional<ProvisionalUpstreamProfile> findUpstreamProfile(long enterpriseId);
}
