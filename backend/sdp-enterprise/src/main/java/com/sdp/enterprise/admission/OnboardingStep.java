package com.sdp.enterprise.admission;

/**
 * 入驻引导的步骤，先后就是这里的顺序（DN-04：认证 → 协议 → 粒度与价格设置 → 密钥 → 联调 → 规则 → 映射 → 首次上传；
 * 经厂家邀请入驻的开头多一步“确认带动关系”，DN-100）。名称照原型下游工作台的入驻引导。
 *
 * <p>步骤的状态由办理那一步的业务动作通过 {@link OnboardingProgressService} 标，不是人手工勾的。
 * 每一步由谁来标见 backend/README.md 的“下游准入与入驻”一节。
 */
public enum OnboardingStep {

    /** 只有经厂家邀请入驻的企业有这一步：有了记录才显示。 */
    REFERRAL_CONFIRM("确认带动关系", false, false),

    /** 货袋子的企业认证加上准入审核：提交准入申请时开始，准入通过时完成。 */
    CERTIFICATION("企业认证", false, false),

    AGREEMENT("签署《数据授权协议》", false, false),

    UPLOAD_SETTINGS("粒度与价格设置", false, true),

    APP_KEY("创建应用与密钥", true, true),

    SANDBOX("沙箱联调", true, true),

    UPLOAD_RULES("设置上传条件规则", false, true),

    MAPPING("物料与仓库映射", true, true),

    FIRST_UPLOAD("首次上传", false, true);

    /** 只经营非钢材的企业不设置价格，“粒度与价格设置”一步只有粒度（DN-130）。 */
    private static final String UPLOAD_SETTINGS_NON_STEEL = "粒度设置";

    private final String title;
    private final boolean technical;
    private final boolean afterAdmission;

    OnboardingStep(String title, boolean technical, boolean afterAdmission) {
        this.title = title;
        this.technical = technical;
        this.afterAdmission = afterAdmission;
    }

    /** 步骤的名称。 */
    public String title(boolean nonSteelOnly) {
        return this == UPLOAD_SETTINGS && nonSteelOnly ? UPLOAD_SETTINGS_NON_STEEL : title;
    }

    /** 是不是技术步骤：可以交给接口对接员办（原型里是密钥、联调、映射三步）。 */
    public boolean technical() {
        return technical;
    }

    /** 是不是准入通过以后才能办的步骤。 */
    public boolean afterAdmission() {
        return afterAdmission;
    }

    /** 是不是每家企业都有的步骤；“确认带动关系”只有经厂家邀请入驻的才有。 */
    public boolean always() {
        return this != REFERRAL_CONFIRM;
    }
}
