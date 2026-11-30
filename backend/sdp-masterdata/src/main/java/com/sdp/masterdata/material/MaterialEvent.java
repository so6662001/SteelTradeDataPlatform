package com.sdp.masterdata.material;

/**
 * 材质牌号的领域事件，在变更提交以后经 Spring 的事件机制发出（进程内，不保证送达：应用在提交以后、发出之前停了就没有了；
 * 要保证不丢的用法，听的一方要自己能按牌号表的现状补做）。
 *
 * <p>现在只有 {@link MaterialEventLogger} 在听，只写日志。要接的地方：字典缓存失效和字典版本（T-M1-06）。
 */
public sealed interface MaterialEvent {

    /**
     * 牌号新增、修改、启用、停用了，或者它的别名保存了。
     *
     * @param gradeId   牌号标识
     * @param gradeCode 标准牌号
     * @param action    做了什么
     */
    record GradeChanged(long gradeId, String gradeCode, MaterialChangeLogEntry.Action action)
            implements MaterialEvent {
    }
}
