package com.sdp.common.params;

import com.sdp.common.error.BizException;
import java.util.List;

/**
 * 整份规则只有一个对象的变更类型的基类：带动奖励规则、非钢材规模档这类“一整份一起改”的内容用它，
 * 只要给出编码、名称、申请编号前缀、归哪项功能管，再实现 {@link #normalize(String)} 检查内容。
 * 对象键固定是 {@link #OBJECT_KEY}。
 */
public abstract class SingleObjectChangeType implements ReviewableChangeType {

    /** 只有一个对象时的对象键。 */
    public static final String OBJECT_KEY = "default";

    private final String code;
    private final String label;
    private final String numberPrefix;
    private final ChangeAccess access;

    protected SingleObjectChangeType(String code, String label, String numberPrefix, ChangeAccess access) {
        this.code = code;
        this.label = label;
        this.numberPrefix = numberPrefix;
        this.access = access;
    }

    /**
     * 检查提交上来的内容，返回整理以后的写法。
     *
     * @throws BizException 内容不合要求（{@link ParamErrorCode#VALUE_INVALID}），说明会给提交的人看
     */
    protected abstract String normalize(String rawValue);

    @Override
    public final String code() {
        return code;
    }

    @Override
    public final String label() {
        return label;
    }

    @Override
    public final String numberPrefix() {
        return numberPrefix;
    }

    @Override
    public final List<String> objectKeys() {
        return List.of(OBJECT_KEY);
    }

    @Override
    public final ChangeAccess access(String objectKey) {
        requireObject(objectKey);
        return access;
    }

    @Override
    public String objectName(String objectKey) {
        requireObject(objectKey);
        return label;
    }

    @Override
    public final String normalize(String objectKey, String rawValue) {
        requireObject(objectKey);
        return normalize(rawValue);
    }

    private static void requireObject(String objectKey) {
        if (!OBJECT_KEY.equals(objectKey)) {
            throw new BizException(ParamErrorCode.UNKNOWN_OBJECT);
        }
    }
}
