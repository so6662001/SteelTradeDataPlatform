package com.sdp.app.downstream.priceupload;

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
 * 价格上传的九个接口声明的是哪个权限点（不起应用，直接看控制器上的标注）。
 *
 * <p>权限表不变：权限矩阵里“价格上传开关、范围、清除”这一行（Feature.DN_PRICE_UPLOAD）只有企业管理员能操作，
 * 别的三个角色看不到。走 HTTP 的测试（DownstreamPriceUploadApiTest）按四个替身账号各走一遍；这里直接核对九个接口用的
 * 都是这一行，没有借用“上传粒度”“规格写法声明”那两行（那两行别的角色能看）。
 */
class DownstreamPriceUploadPermissionTest {

    @Test
    void 九个接口都声明价格上传这一行的权限_看的三个要查看_改的六个要操作() {
        Map<String, String> declared = new TreeMap<>();
        for (Method method : DownstreamPriceUploadController.class.getDeclaredMethods()) {
            if (!Modifier.isPublic(method.getModifiers()) || method.isSynthetic()) {
                continue;
            }
            RequirePermission permission = method.getAnnotation(RequirePermission.class);
            assertThat(permission).as("接口方法 %s 要声明权限", method.getName()).isNotNull();
            declared.put(method.getName(),
                    permission.feature() + " " + permission.level() + " " + permission.action());
        }
        assertThat(declared).containsExactly(entry("changeDefaults", "DN_PRICE_UPLOAD OPERATE ANY"),
                entry("changeScope", "DN_PRICE_UPLOAD OPERATE ANY"),
                entry("changeUsage", "DN_PRICE_UPLOAD OPERATE ANY"), entry("close", "DN_PRICE_UPLOAD OPERATE ANY"),
                entry("get", "DN_PRICE_UPLOAD READ ANY"), entry("listChanges", "DN_PRICE_UPLOAD READ ANY"),
                entry("listPurges", "DN_PRICE_UPLOAD READ ANY"), entry("open", "DN_PRICE_UPLOAD OPERATE ANY"),
                entry("submitPurge", "DN_PRICE_UPLOAD OPERATE ANY"));
    }

    /** 接口测试里四个替身账号各自的期望，和权限矩阵里这一行对得上：矩阵改了，这里先红，提醒接口测试跟着改。 */
    @Test
    void 权限矩阵里这一行_只有企业管理员能看能改_别的三个角色不可见() {
        assertThat(levels(Role.DN_ADMIN)).isEqualTo("看得到 能改");
        assertThat(levels(Role.DN_DATA)).isEqualTo("看不到 不能改");
        assertThat(levels(Role.DN_INTEGRATOR)).isEqualTo("看不到 不能改");
        assertThat(levels(Role.DN_READONLY)).isEqualTo("看不到 不能改");
    }

    private static String levels(Role role) {
        boolean read = RolePermissions.permits(List.of(role), Feature.DN_PRICE_UPLOAD, AccessLevel.READ,
                FeatureAction.ANY);
        boolean operate = RolePermissions.permits(List.of(role), Feature.DN_PRICE_UPLOAD, AccessLevel.OPERATE,
                FeatureAction.ANY);
        return (read ? "看得到" : "看不到") + " " + (operate ? "能改" : "不能改");
    }
}
