package com.sdp.masterdata.category;

import java.util.List;

/**
 * 品类树的领域事件，在变更提交以后经 Spring 的事件机制发出（进程内，不保证送达：应用在提交以后、发出之前停了就没有了；
 * 要保证不丢的用法，听的一方要自己能按品类树的现状补做）。
 *
 * <p>现在只有 {@link CategoryEventLogger} 在听，只写日志。要接的地方：
 * <ul>
 *   <li>{@link AcceptanceChanged}：受理范围扩大以后“通知登记意向的企业重新提交”（PRD 08 第 8.2 节“受理范围扩大，可以接入”，
 *       SM-03 登记意向 → 待审核），由下游准入那一边接；</li>
 *   <li>全部事件：字典缓存失效（T-M1-06）；</li>
 *   <li>{@link ProductMoved}、{@link CategoryChanged}：大类变更按权限变更管理（MD-32），变更流程（T-M1-05）在生效前
 *       已经评估过影响，生效以后厂家资格、经营大类申报那边按它重新对应。</li>
 * </ul>
 */
public sealed interface CategoryEvent {

    /**
     * 受理范围变了。
     *
     * @param acceptedCodes 新纳入受理范围的大类编码（包括一建好就在受理范围内的新大类）
     * @param removedCodes  移出受理范围的大类编码
     */
    record AcceptanceChanged(List<String> acceptedCodes, List<String> removedCodes) implements CategoryEvent {

        public AcceptanceChanged {
            acceptedCodes = List.copyOf(acceptedCodes);
            removedCodes = List.copyOf(removedCodes);
        }
    }

    /**
     * 大类新增、修改、启用、停用了。
     *
     * @param categoryId   大类标识
     * @param categoryCode 大类编码
     * @param action       做了什么
     */
    record CategoryChanged(long categoryId, String categoryCode, CategoryChangeLogEntry.Action action)
            implements CategoryEvent {
    }

    /**
     * 品名新增、修改、启用、停用了，或者它的兼容性规则保存了。
     *
     * @param productId    品名标识
     * @param categoryCode 所属大类的编码
     * @param action       做了什么
     */
    record ProductChanged(long productId, String categoryCode, CategoryChangeLogEntry.Action action)
            implements CategoryEvent {
    }

    /**
     * 品名移到了别的大类。
     *
     * @param productId        品名标识
     * @param fromCategoryCode 原来的大类
     * @param toCategoryCode   移到的大类
     */
    record ProductMoved(long productId, String fromCategoryCode, String toCategoryCode) implements CategoryEvent {
    }
}
