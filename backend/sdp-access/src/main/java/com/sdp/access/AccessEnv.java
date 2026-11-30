package com.sdp.access;

/**
 * 应用所在的环境（US-D06）：正式环境和沙箱环境各有自己的地址、应用标识和密钥，互不通用。
 *
 * <p>应用标识和密钥的开头照原型 downstream/api-access.html：正式环境的应用标识以 hy 开头、密钥以 sk_live_ 开头，
 * 沙箱的以 sbx、sk_test_ 开头，一眼能看出是哪个环境的。
 */
public enum AccessEnv {

    PROD("正式环境", "hy", "sk_live_"),
    SANDBOX("沙箱环境", "sbx", "sk_test_");

    private final String label;
    private final String appKeyPrefix;
    private final String secretPrefix;

    AccessEnv(String label, String appKeyPrefix, String secretPrefix) {
        this.label = label;
        this.appKeyPrefix = appKeyPrefix;
        this.secretPrefix = secretPrefix;
    }

    public String label() {
        return label;
    }

    public String appKeyPrefix() {
        return appKeyPrefix;
    }

    public String secretPrefix() {
        return secretPrefix;
    }
}
