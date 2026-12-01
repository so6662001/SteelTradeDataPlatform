package com.sdp.app.downstream.uploadsetting;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.access.setting.SpecWritingProduct;
import com.sdp.common.app.SdpDatabase;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnv;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * 守卫：sdp-access 里写死的“能声明规格写法的品名”（焊管、镀锌管的品名标识和名称）和主数据对得上。
 *
 * <p>sdp-access 不能引用 sdp-masterdata，所以 {@link SpecWritingProduct} 里的两个品名标识是照主数据的初始数据写死的。
 * 这里对着业务库核两件事：这两个标识在品名表里确实叫焊管、镀锌管；规格按公称口径归一（只写数值时有“公称口径还是外径”
 * 之分）的品名正好是这两个。主数据以后给别的品名也配了公称口径归一，或者这两个品名改了，这个测试会失败，
 * 提醒把 SpecWritingProduct 一起改掉。只读，不写任何数据。
 */
@SdpIntegrationTest
class SpecWritingProductGuardTest {

    private static JdbcTemplate admin;

    @BeforeAll
    static void connect() {
        SdpTestEnv env = SdpTestEnv.get();
        admin = new JdbcTemplate(new DriverManagerDataSource(env.tidbUrl(SdpDatabase.BIZ), env.tidbAdminAccount(),
                env.tidbPassword(env.tidbAdminAccount())));
    }

    @Test
    void 写死的两个品名标识_在品名表里就是焊管和镀锌管_都启用着() {
        for (SpecWritingProduct product : SpecWritingProduct.values()) {
            List<String> rows = admin.queryForList(
                    "SELECT CONCAT(name, ' ', status) FROM md_product WHERE product_id = ?", String.class,
                    product.productId());
            assertThat(rows).as("品名标识 %d", product.productId()).containsExactly(product.productName() + " ENABLED");
        }
    }

    @Test
    void 规格按公称口径归一的品名_正好是写死的这两个() {
        List<Long> nominal = admin.queryForList(
                "SELECT product_id FROM md_dim_def WHERE spec_norm = 'NOMINAL_DN' ORDER BY product_id", Long.class);
        assertThat(nominal).containsExactlyElementsOf(
                Arrays.stream(SpecWritingProduct.values()).map(SpecWritingProduct::productId).sorted().toList());
    }
}
