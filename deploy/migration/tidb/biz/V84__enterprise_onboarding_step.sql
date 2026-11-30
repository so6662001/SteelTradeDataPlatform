-- 下游企业的入驻步骤进度（T-M1-10，DN-04）：企业做到了入驻引导的哪一步。
-- 一家企业的一个步骤一行；没有行就是“未开始”。步骤有哪些、先后顺序在代码里（OnboardingStep），不在表里。
-- 行由办理那一步的业务动作写（提交准入申请、确认协议、创建密钥等），不是人手工勾的。
-- 不是大表：最多“下游企业数 × 9”行。只按企业读，走主键（企业标识开头）。
CREATE TABLE enterprise_onboarding_step (
    enterprise_id BIGINT      NOT NULL COMMENT '企业标识',
    step_code     VARCHAR(32) NOT NULL COMMENT '步骤：REFERRAL_CONFIRM 确认带动关系，CERTIFICATION 企业认证，AGREEMENT 签署《数据授权协议》，UPLOAD_SETTINGS 粒度与价格设置，APP_KEY 创建应用与密钥，SANDBOX 沙箱联调，UPLOAD_RULES 设置上传条件规则，MAPPING 物料与仓库映射，FIRST_UPLOAD 首次上传',
    status        VARCHAR(8)  NOT NULL COMMENT '状态：DOING 进行中，DONE 已完成',
    started_at    DATETIME(3) NOT NULL COMMENT '开始的时间',
    completed_at  DATETIME(3) NULL     COMMENT '最近一次完成的时间；进行中时是空',
    updated_at    DATETIME(3) NOT NULL COMMENT '最近一次修改的时间',
    PRIMARY KEY (enterprise_id, step_code) CLUSTERED
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '下游企业的入驻步骤进度';
