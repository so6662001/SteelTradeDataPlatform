package com.sdp.masterdata.change;

import java.util.List;

/**
 * 把一组操作依次做掉。要在调用方已经开好的业务库事务里调用：整组一起提交或者一起回滚。
 * 正式的实现是 {@link ModuleChangeOpExecutor}（调四个模块的改动入口）；流程自己的测试里换成替身。
 */
public interface ChangeOpExecutor {

    /**
     * @param trial true 是试做：调用方随后回滚事务，什么都不会留下。试做不写操作留痕、不发事件，
     *              只为了按现在的主数据把每个操作校验一遍、得到影响评估要用的内容
     * @throws com.sdp.common.error.BizException 有操作不合规则：带的是那个模块自己的错误码，提示里写明是第几个操作
     */
    List<OpResult> execute(List<ChangeOp> ops, OpContext context, boolean trial);
}
