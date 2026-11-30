package com.sdp.masterdata.mill;

import com.sdp.masterdata.material.MaterialChangeLogEntry;
import java.util.List;

/**
 * 生产厂家与品牌的领域事件，在变更提交以后经 Spring 的事件机制发出（进程内，不保证送达：应用在提交以后、发出之前停了就没有了；
 * 要保证不丢的用法，听的一方要自己能按品牌表的现状补做）。
 *
 * <p>现在只有 {@code MaterialEventLogger} 在听，只写日志。要接的地方：
 * <ul>
 *   <li>全部事件：字典缓存失效和字典版本（T-M1-06）；</li>
 *   <li>{@link BrandOwnerChanged}，以及 {@link BrandChanged} 里的启用、停用、适用大类变化：哪些品牌算本厂品牌变了，
 *       按品牌披露的地方（D-08）要重新判断，不能接着用旧的结论。</li>
 * </ul>
 */
public sealed interface MillEvent {

    /**
     * 生产厂家新增、修改了。
     *
     * @param millId 生产厂家标识
     * @param action 做了什么
     */
    record MillChanged(long millId, MaterialChangeLogEntry.Action action) implements MillEvent {
    }

    /**
     * 品牌新增、修改、启用、停用了，或者它适用的大类、别名保存了。
     *
     * @param brandId       品牌标识
     * @param categoryCodes 变更以后适用的大类；保存大类和别名时还包括被去掉的大类
     * @param action        做了什么
     */
    record BrandChanged(long brandId, List<String> categoryCodes, MaterialChangeLogEntry.Action action)
            implements MillEvent {

        public BrandChanged {
            categoryCodes = List.copyOf(categoryCodes);
        }
    }

    /**
     * 品牌登记在谁名下变了：关联、改关联、解除关联。
     *
     * @param brandId          品牌标识
     * @param fromEnterpriseId 原来登记在哪家企业名下；原来没有关联时为 null
     * @param toEnterpriseId   现在登记在哪家企业名下；解除关联时为 null
     */
    record BrandOwnerChanged(long brandId, Long fromEnterpriseId, Long toEnterpriseId) implements MillEvent {
    }
}
