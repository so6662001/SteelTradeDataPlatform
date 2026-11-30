-- 证明材料清单的配置（T-M1-08，OP-25，原型“材料清单配置”）：申请资格要交哪些材料、每项核对什么。
-- 运营增加、编辑、启用停用；不删除，停用的不再要求。修改带行版本号（WHERE row_version = 原版本号）。
-- 不是大表（十几行）。按主键点查；取全部按主键范围读。
CREATE TABLE qualification_material_item (
    item_id     BIGINT       NOT NULL COMMENT '清单项标识，雪花（初始的几条用 1 到 8）',
    scope       VARCHAR(16)  NOT NULL COMMENT '适用品类：ALL 全部品类（整份申请一份），STEEL_EACH 钢材各大类（每个申报的钢材大类一份），NON_STEEL_EACH 非钢材各大类',
    name        VARCHAR(100) NOT NULL COMMENT '材料名称',
    check_point VARCHAR(300) NOT NULL COMMENT '核对要点',
    requirement VARCHAR(16)  NOT NULL COMMENT '要求：REQUIRED 必传，ANY_OF_GROUP 同组任选其一',
    group_name  VARCHAR(60)  NULL     COMMENT '同组任选其一的是哪一组（组名）；必传的为空',
    enabled     TINYINT      NOT NULL COMMENT '是不是启用：1 启用，0 停用',
    sort_no     INT          NOT NULL COMMENT '显示的顺序，从小到大',
    row_version INT          NOT NULL COMMENT '行版本号，从 1 起，每改一次加 1',
    updated_by  BIGINT       NULL     COMMENT '最近一次修改的人的用户标识；初始的几条为空',
    created_at  DATETIME(3)  NOT NULL COMMENT '建立时间',
    updated_at  DATETIME(3)  NOT NULL COMMENT '最近一次修改的时间',
    PRIMARY KEY (item_id) CLUSTERED
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '厂家资格证明材料清单的配置';
