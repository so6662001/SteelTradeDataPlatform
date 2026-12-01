package com.sdp.access.setting;

import com.sdp.access.AccessEnv;
import com.sdp.access.AccessTime;
import com.sdp.access.setting.persistence.biz.JdbcSpecWritingStore;
import com.sdp.common.error.BizException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.EnumMap;
import java.util.Map;

/**
 * 给规格归一的只读入口：给定企业、环境、品名、平台收到这批数据的时间，返回那一刻生效的规格写法声明
 * （DN-131、PV-131：声明只对之后上传的数据生效，不改已经入库的数据的归类）。
 *
 * <p>只读规格写法声明这一张表，不改任何东西，不留痕，不依赖登录态、审计、通知。企业、环境由调用的一方从已经验过签的应用上取。
 * 归一时怎么用上声明是 T-M2-09 的事，{@code SpecNormalizer} 现在没有用它；运营只对某一家企业确认的写法和声明谁优先、
 * 已经在待归一队列里的行怎么办（需求文档 N-92，OQ-225）也不在这里。
 *
 * <p><b>业务方 2026-12-01 确认</b>（需求文档 V0.15 的 DN-131 第（4）点，PRD V1.4 的 08 第 3.3 节）：“之后上传”按平台收到这批数据的时间
 * 和声明的生效时间比，不按业务日期。所以企业改声明以后更正、补传的历史业务日期的数据按新声明归类，
 * 这部分前后差是残余风险，归 N-90，不另加限制；已经入库的数据不重新归类。
 * 收到的时间不早于生效时间（正好相等也算〔开发设计〕）就用这条声明。那一刻还没有声明过的、不是焊管和镀锌管的品名，都是自动识别。
 *
 * <p>这里不做缓存。一批数据只有一个收到的时间：一批里问一次（{@link #writingsAt}）就够，不要一行查一次库。
 * 过去某一刻生效的声明以后不会变（只插入、生效时间只会更晚），调用的一方可以按“企业、环境、收到的时间”记住结果；
 * 但收到的时间比现在晚的不能记〔开发设计〕。
 */
public final class SpecWritingReader {

    private final JdbcSpecWritingStore declarations;

    public SpecWritingReader(JdbcSpecWritingStore declarations) {
        this.declarations = declarations;
    }

    /**
     * 这家企业这个环境的这个品名，在平台收到数据的那一刻生效的声明。
     *
     * @param productId  主数据的品名标识；不是焊管、镀锌管的一律是自动识别
     * @param receivedAt 平台收到这批数据的时间
     */
    public SpecWriting writingAt(long enterpriseId, AccessEnv env, long productId, Instant receivedAt) {
        if (env == null || receivedAt == null) {
            throw new BizException(UploadSettingErrorCode.UPLOAD_SETTING_REQUEST_INVALID);
        }
        if (SpecWritingProduct.of(productId).isEmpty()) {
            return SpecWriting.DEFAULT;
        }
        // 截到微秒再比：不到一微秒的零头交给驱动和数据库去处理，有的会进位，早一点点的就成了“不早于”
        LocalDateTime moment = LocalDateTime.ofInstant(receivedAt, AccessTime.ZONE).truncatedTo(ChronoUnit.MICROS);
        return declarations.at(enterpriseId, env, productId, moment).map(SpecWritingDeclaration::toWriting)
                .orElse(SpecWriting.DEFAULT);
    }

    /** 同上，一次把焊管、镀锌管的都取出来。 */
    public Map<SpecWritingProduct, SpecWriting> writingsAt(long enterpriseId, AccessEnv env, Instant receivedAt) {
        Map<SpecWritingProduct, SpecWriting> all = new EnumMap<>(SpecWritingProduct.class);
        for (SpecWritingProduct product : SpecWritingProduct.values()) {
            all.put(product, writingAt(enterpriseId, env, product.productId(), receivedAt));
        }
        return all;
    }
}
