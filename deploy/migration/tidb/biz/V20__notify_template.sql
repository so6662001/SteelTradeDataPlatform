-- 通知模板里后台改过的部分（T-M0-11，US-S14“模板可在后台配置”，OP-12）。
-- 通知事件、接收角色、变量、默认模板登记在代码里（com.sdp.common.notify.NotifyEvent），对着 PRD 08 第 8 节逐条核对；
-- 这张表只放运营在后台改过的：一个事件的一个通道一行。没有行就用代码里登记的默认模板，恢复默认就是删掉这一行。
-- 最多“事件数乘以通道数”行（现在是 55 乘 4），不是大表。
CREATE TABLE notify_template (
    event_code            VARCHAR(64)   NOT NULL COMMENT '通知事件编码',
    channel               VARCHAR(16)   NOT NULL COMMENT '通道：IN_APP 站内信，SMS 短信，EMAIL 邮件，WECHAT 微信',
    enabled               TINYINT       NOT NULL COMMENT '这个通道发不发：1 发，0 不发。站内信恒为 1',
    title_template        VARCHAR(120)  NOT NULL COMMENT '站内信的标题模板，变量写成 {名字}；外部通道为空',
    body_template         VARCHAR(1000) NOT NULL COMMENT '站内信的正文模板；外部通道为空',
    channel_template_code VARCHAR(64)   NOT NULL COMMENT '外部通道在通道一侧报备的固定模板的编码；站内信为空',
    version               INT           NOT NULL COMMENT '版本号，从 1 起，每改一次加 1，用来发现两个人同时改',
    updated_by            BIGINT        NOT NULL COMMENT '最后修改人的用户标识',
    updated_at            DATETIME(3)   NOT NULL COMMENT '最后修改时间',
    PRIMARY KEY (event_code, channel) CLUSTERED
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '通知模板（后台改过的部分）';
