package com.sdp.access.rule;

/**
 * 规则版本保存以后要知道的一方（现在是入驻步骤“设置上传条件规则”）。由引用这个模块的应用提供；没有就没人听。
 *
 * <p>在保存的那个业务库事务里调用：这里抛异常，保存一起回滚。
 */
public interface UploadRuleListener {

    /**
     * @param first 是不是这家企业这种数据类型保存的第一个版本
     */
    void onSaved(long enterpriseId, UploadRuleDataType dataType, boolean first);
}
