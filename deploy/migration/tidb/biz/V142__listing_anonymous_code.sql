-- 匿名编号（T-M1-11，PV-73，PRD 05 的 ANONYMOUS_CODE）：一家下游企业在一个购买主体（上游主体）那里的匿名编号，一对一行。
-- 同一家企业在不同购买主体那里的编号互不相同，厂家之间拿编号对不上是同一家企业；编号定了以后不变，
-- 不随企业改名、改上架方式变化（匿名改实名以后编号也留着）。实名与编号的对应关系只在平台内部。
-- 这里只存随机的序号部分（一个字母加四位数字，不含注册地、规模、入驻顺序）；编号开头的大区和大类简称是展示时拼的。
-- 同一个购买主体下面序号不重复，由唯一键保证：撞了的那一行插不进去，换一个序号再插。
-- 只插入，不修改不删除。只有业务后台读写；下游业务服务、上游业务服务的账号都不授权。
-- 规模：已上架的下游企业数乘以购买主体数。按 2 万家企业、500 个购买主体是 1000 万行，按 1 亿行设计。
-- 没有业务日期，不分区。所有读写都带 enterprise_id（主键开头）；“这个购买主体下面有没有这个序号”只由唯一键回答，不查。
-- sdp:big-table 行数是上架企业数乘以购买主体数，按 1 亿行设计
CREATE TABLE listing_anonymous_code (
    enterprise_id BIGINT      NOT NULL COMMENT '下游企业的企业标识',
    buyer_id      BIGINT      NOT NULL COMMENT '购买主体的标识',
    code_suffix   VARCHAR(8)  NOT NULL COMMENT '编号的序号部分：一个大写字母加四位数字，随机分配，同一个购买主体下面不重复',
    created_at    DATETIME(3) NOT NULL COMMENT '生成时间',
    PRIMARY KEY (enterprise_id, buyer_id) CLUSTERED,
    UNIQUE KEY uk_lac_buyer_code (buyer_id, code_suffix)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '匿名编号';
