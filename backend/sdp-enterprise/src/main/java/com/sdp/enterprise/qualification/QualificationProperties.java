package com.sdp.enterprise.qualification;

import java.time.Duration;
import java.util.List;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 厂家资格认证的配置项，前缀 sdp.enterprise.qualification。
 *
 * <p>这几项 PRD 08 第 7 节的参数总表里没有，所以是应用配置而不是参数中心的参数；业务方定了要在后台可调时再搬过去。
 */
@ConfigurationProperties(prefix = "sdp.enterprise.qualification")
public class QualificationProperties {

    /** 到期前几天各提醒一次（原型厂家端：到期前 60 天、30 天、7 天各提醒一次）。 */
    private List<Integer> expiryRemindDays = List.of(60, 30, 7);

    /** 到期检查（发提醒、把过了有效期的资格改成已到期）隔多久跑一遍。0 是这个应用不跑；默认不跑，业务后台里打开。 */
    private Duration expiryCheckInterval = Duration.ZERO;

    /** 一份证明材料最大多少字节。 */
    private long materialMaxBytes = 10L * 1024 * 1024;

    /** 证明材料允许的文件类型。 */
    private Set<String> materialContentTypes = Set.of("application/pdf", "image/jpeg", "image/png");

    /** 运营查看证明材料时，限时下载地址的有效期。 */
    private Duration materialLinkTtl = Duration.ofMinutes(10);

    public List<Integer> getExpiryRemindDays() {
        return expiryRemindDays;
    }

    public void setExpiryRemindDays(List<Integer> expiryRemindDays) {
        this.expiryRemindDays = expiryRemindDays == null ? List.of()
                : expiryRemindDays.stream().filter(days -> days != null && days > 0).distinct()
                        .sorted((a, b) -> Integer.compare(b, a)).toList();
    }

    public Duration getExpiryCheckInterval() {
        return expiryCheckInterval;
    }

    public void setExpiryCheckInterval(Duration expiryCheckInterval) {
        this.expiryCheckInterval = expiryCheckInterval;
    }

    public long getMaterialMaxBytes() {
        return materialMaxBytes;
    }

    public void setMaterialMaxBytes(long materialMaxBytes) {
        this.materialMaxBytes = materialMaxBytes;
    }

    public Set<String> getMaterialContentTypes() {
        return materialContentTypes;
    }

    public void setMaterialContentTypes(Set<String> materialContentTypes) {
        this.materialContentTypes = materialContentTypes == null ? Set.of() : Set.copyOf(materialContentTypes);
    }

    public Duration getMaterialLinkTtl() {
        return materialLinkTtl;
    }

    public void setMaterialLinkTtl(Duration materialLinkTtl) {
        this.materialLinkTtl = materialLinkTtl;
    }

    /** 最早的一档提醒是到期前几天；没有配提醒是 0。厂家在这之前不能提交到期复核。 */
    public int renewalWindowDays() {
        return expiryRemindDays.stream().mapToInt(Integer::intValue).max().orElse(0);
    }
}
