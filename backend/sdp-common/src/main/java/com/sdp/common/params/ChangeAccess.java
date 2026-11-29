package com.sdp.common.params;

import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.FeatureAction;
import com.sdp.common.auth.Permissions;

/**
 * 一类变更（或者其中一个对象）归权限矩阵里的哪一项功能管，提交和复核各要哪个动作。
 * 判断用的是 {@code RolePermissions} 那一份矩阵，这里不另外定义权限。
 *
 * <p>矩阵里这项功能的格子不带限定时，两个动作都用 {@link FeatureAction#ANY}；
 * 格子带限定的（例如“●（复核）”），写明提交、复核各是哪个动作。
 *
 * @param feature      功能
 * @param submitAction 提交变更要有的动作
 * @param reviewAction 复核（通过、驳回）要有的动作
 */
public record ChangeAccess(Feature feature, FeatureAction submitAction, FeatureAction reviewAction) {

    public static ChangeAccess of(Feature feature) {
        return new ChangeAccess(feature, FeatureAction.ANY, FeatureAction.ANY);
    }

    /** 当前登录的人能不能看。 */
    public boolean canView() {
        return Permissions.has(feature, AccessLevel.READ);
    }

    public boolean canSubmit() {
        return Permissions.has(feature, AccessLevel.OPERATE, submitAction);
    }

    public boolean canReview() {
        return Permissions.has(feature, AccessLevel.OPERATE, reviewAction);
    }
}
