package com.sdp.app.downstream.uploadsetting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;

import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.FeatureAction;
import com.sdp.common.auth.RequirePermission;
import com.sdp.common.auth.Role;
import com.sdp.common.auth.RolePermissions;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

/**
 * 规格写法声明的三个接口声明的是哪个权限点（不起应用，直接看控制器上的标注）。
 *
 * <p>业务方 2026-12-01 确认：企业管理员和数据管理员都能改，接口对接员只能看；只读成员暂按看不到（OQ-261）。
 * 走 HTTP 的测试（DownstreamSpecWritingApiTest）按四个替身账号各走一遍；这里直接核对三个接口用的都是
 * 权限矩阵里“规格写法声明”这一行（Feature.DN_SPEC_WRITING），没有借用“上传粒度”（那一行数据管理员只能看）。
 */
class DownstreamSpecWritingPermissionTest {

    @Test
    void 三个接口都声明规格写法声明这一行的权限_看的两个要查看_改的一个要操作() {
        Map<String, String> declared = new TreeMap<>();
        for (Method method : DownstreamSpecWritingController.class.getDeclaredMethods()) {
            if (!Modifier.isPublic(method.getModifiers()) || method.isSynthetic()) {
                continue;
            }
            RequirePermission permission = method.getAnnotation(RequirePermission.class);
            assertThat(permission).as("接口方法 %s 要声明权限", method.getName()).isNotNull();
            declared.put(method.getName(),
                    permission.feature() + " " + permission.level() + " " + permission.action());
        }
        assertThat(declared).containsExactly(entry("change", "DN_SPEC_WRITING OPERATE ANY"),
                entry("list", "DN_SPEC_WRITING READ ANY"), entry("listChanges", "DN_SPEC_WRITING READ ANY"));
    }

    /** 接口测试里四个替身账号各自的期望，和权限矩阵里这一行对得上：矩阵改了，这里先红，提醒接口测试跟着改。 */
    @Test
    void 权限矩阵里这一行_企业管理员和数据管理员操作_接口对接员只读_只读成员不可见() {
        assertThat(levels(Role.DN_ADMIN)).isEqualTo("看得到 能改");
        assertThat(levels(Role.DN_DATA)).isEqualTo("看得到 能改");
        assertThat(levels(Role.DN_INTEGRATOR)).isEqualTo("看得到 不能改");
        assertThat(levels(Role.DN_READONLY)).isEqualTo("看不到 不能改");
    }

    private static String levels(Role role) {
        boolean read = RolePermissions.permits(List.of(role), Feature.DN_SPEC_WRITING, AccessLevel.READ,
                FeatureAction.ANY);
        boolean operate = RolePermissions.permits(List.of(role), Feature.DN_SPEC_WRITING, AccessLevel.OPERATE,
                FeatureAction.ANY);
        return (read ? "看得到" : "看不到") + " " + (operate ? "能改" : "不能改");
    }
}
