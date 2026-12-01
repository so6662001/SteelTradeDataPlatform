package com.sdp.app.gateway.uploadsetting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.access.AccessEnv;
import com.sdp.access.gateway.UploadSettingGatewayReader;
import com.sdp.access.gateway.UploadSettingGatewayReader.PendingSwitch;
import com.sdp.access.gateway.UploadSettingGatewayReader.PriceDefaults;
import com.sdp.access.gateway.UploadSettingGatewayReader.PriceScope;
import com.sdp.access.gateway.UploadSettingGatewayReader.PriceUpload;
import com.sdp.access.gateway.UploadSettingGatewayReader.Setting;
import com.sdp.app.gateway.open.OpenCaller;
import com.sdp.app.gateway.open.OpenErrorCode;
import com.sdp.app.gateway.web.UploadSettingController;
import com.sdp.app.gateway.web.UploadSettingController.OpenUploadSetting;
import com.sdp.common.error.BizException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * 上传设置查询的处理方法本身（不起网关）：集成测试里摆不出来的两种局面——验签通过以后应用恰好被删掉了、
 * 价格上传已经开启（T-M2-05 做出来以后才会有）。
 */
class UploadSettingControllerTest {

    private static final OpenCaller CALLER = new OpenCaller(9_640_650L, 9_640_650_001L, "ak_test_ups", AccessEnv.PROD,
            "SRC-HQ");

    /** 记下被问的是哪家企业、哪个环境、哪个来源系统，照给定的答。 */
    private static final class FixedReader extends UploadSettingGatewayReader {

        private final Optional<Setting> answer;
        private final List<String> asked = new ArrayList<>();

        FixedReader(Optional<Setting> answer) {
            super(null);
            this.answer = answer;
        }

        @Override
        public Optional<Setting> find(long enterpriseId, AccessEnv env, String sourceSystem) {
            asked.add(enterpriseId + " " + env + " " + sourceSystem);
            return answer;
        }
    }

    @Test
    void 验签通过以后找不到这个来源系统_答应用不存在_不把模块里的错误码漏出去() {
        FixedReader reader = new FixedReader(Optional.empty());
        assertThatThrownBy(() -> new UploadSettingController(reader).settings(CALLER))
                .isInstanceOfSatisfying(BizException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(OpenErrorCode.INVALID_APP));
        assertThat(reader.asked).as("企业、环境、来源系统都取自验签通过的应用").containsExactly("9640650 PROD SRC-HQ");
    }

    @Test
    void 价格上传开启以后_范围和口径默认值原样带出去_没有待生效的切换是null() {
        Setting setting = new Setting("SRC-HQ", "DAILY_SUMMARY", LocalDate.of(2026, 10, 1), null,
                new PriceUpload(true, new PriceScope(List.of("建材"), List.of("螺纹钢"), List.of("沙钢"), List.of("一号库")),
                        new PriceDefaults(true, "仓库自提", "理计")));
        OpenUploadSetting data = new UploadSettingController(new FixedReader(Optional.of(setting))).settings(CALLER)
                .data();

        assertThat(data.sourceSystem()).isEqualTo("SRC-HQ");
        assertThat(data.grain()).isEqualTo("DAILY_SUMMARY");
        assertThat(data.grainEffectiveFrom()).isEqualTo(LocalDate.of(2026, 10, 1));
        assertThat(data.pendingSwitch()).isNull();
        assertThat(data.priceUpload().enabled()).isTrue();
        assertThat(data.priceUpload().scope().categories()).containsExactly("建材");
        assertThat(data.priceUpload().scope().products()).containsExactly("螺纹钢");
        assertThat(data.priceUpload().scope().mills()).containsExactly("沙钢");
        assertThat(data.priceUpload().scope().warehouses()).containsExactly("一号库");
        assertThat(data.priceUpload().defaults().taxIncluded()).isTrue();
        assertThat(data.priceUpload().defaults().priceTerm()).isEqualTo("仓库自提");
        assertThat(data.priceUpload().defaults().weightMode()).isEqualTo("理计");
    }

    @Test
    void 有待生效的切换_目标粒度和生效业务日期带出去() {
        Setting setting = new Setting("SRC-HQ", "LINE", LocalDate.of(2026, 9, 21),
                new PendingSwitch("DAILY_SUMMARY", LocalDate.of(2026, 12, 10)), new PriceUpload(false, null, null));
        OpenUploadSetting data = new UploadSettingController(new FixedReader(Optional.of(setting))).settings(CALLER)
                .data();

        assertThat(data.pendingSwitch().toGrain()).isEqualTo("DAILY_SUMMARY");
        assertThat(data.pendingSwitch().effectiveDate()).isEqualTo(LocalDate.of(2026, 12, 10));
        assertThat(data.priceUpload().enabled()).isFalse();
        assertThat(data.priceUpload().scope()).isNull();
        assertThat(data.priceUpload().defaults()).isNull();
    }
}
