package com.sdp.access.setting;

import java.util.Arrays;
import java.util.Optional;

/**
 * 能声明规格写法的品名：焊管、镀锌管（DN-131；方矩管、板材不需要声明）。
 *
 * <p>品名照主数据的标识（md_product.product_id）。sdp-access 不能引用 sdp-masterdata（模块依赖方向），
 * 所以这两个品名的标识写在这里〔自行决定〕：它们是初始数据里固定的标识（迁移 V78），不是运行时生成的。
 * 下游业务服务里有一个守卫测试（SpecWritingProductGuardTest）拿库里的主数据核对：这两个标识确实是焊管、镀锌管，
 * 而且按公称口径归一的品名正好是这两个；主数据那边改了，测试会红。
 *
 * <p>名称是声明页上显示的名字，随这里走，不跟主数据里后来改的名字〔自行决定〕。
 */
public enum SpecWritingProduct {

    WELDED_PIPE(700501L, "焊管"),

    GALVANIZED_PIPE(700502L, "镀锌管");

    private final long productId;
    private final String productName;

    SpecWritingProduct(long productId, String productName) {
        this.productId = productId;
        this.productName = productName;
    }

    /** 主数据里的品名标识。 */
    public long productId() {
        return productId;
    }

    public String productName() {
        return productName;
    }

    /** 这个品名标识是不是能声明规格写法的品名；不是为空。 */
    public static Optional<SpecWritingProduct> of(long productId) {
        return Arrays.stream(values()).filter(each -> each.productId == productId).findFirst();
    }
}
