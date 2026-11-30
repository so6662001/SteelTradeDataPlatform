package com.sdp.enterprise.listing;

/**
 * 订阅上架情况的变更（本模块的领域事件）：上架状态、上架方式、指定厂家的名单、画像每变一次有一个。
 * 把实现注册成 Spring 的 bean 就会收到。上架变更对数据池的影响（M3）从这里接。
 *
 * <p>实现要注意：
 * <ul>
 *   <li>是在改动的事务提交以后、在发起改动的那个应用里调用的（企业自己改的在下游业务服务里，运营审核、下架和系统下架在业务后台里），
 *       要写库自己开事务；</li>
 *   <li>不保证送达：进程在提交之后、调用之前停了，这个事件就没有了；接的一方抛异常只打错误日志，不重发。
 *       不能丢的处理要自己按企业从变更记录（{@link ListingQueries#changesOf}）补读，变更记录和改动在同一个事务里写；</li>
 *   <li>事件里没有企业名称和画像的内容，要的话用 {@link ListingQueries} 查。</li>
 * </ul>
 */
public interface ListingEventListener {

    void onListingChanged(ListingChange change);
}
