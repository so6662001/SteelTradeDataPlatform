-- 统计维度的定义补充和披露层级路径（T-M1-02，US-O12；PRD 05 第 3 节 DIMENSION_TEMPLATE 的 rollup_path；PRD 08 第 3.2、3.3 节）。
-- T-M1-01 的 md_dimension_template_dim 回答“每个模板有哪些维度”；这里回答每个维度“对上游按分段还是按实际取值披露、
-- 取值来自哪里、上报的写法怎么归一”，以及每个模板的披露层级路径。
-- 两张表放在一个脚本里：T-M1-02 只分到 V110 至 V119 十个版本号，一张表一个脚本不够用。执行到一半失败时，
-- 用迁移账号把这个脚本里已经建出来的表删掉再重新执行。
--
-- md_dim_def：product_id 是 0 的一行是这个维度在模板里的默认定义；不是 0 的一行是某个品名另有的定义（整行顶替默认的那一行）。
-- 管材的规格就是这样：模板默认按外径归一，焊管、镀锌管按公称口径，三个方矩管品名按边长。
-- “品名族”不另建表：同一个维度下归一方式相同的品名就是一族，共用规格合并组（方矩管）或公称口径与外径对照表（焊管、镀锌管）。
-- 查法：按 dim_id（加 product_id）走主键；整张表读出来写成主键上的一段范围。几十行的字典，不分区。
CREATE TABLE md_dim_def (
    dim_id        BIGINT      NOT NULL COMMENT '维度标识，同 md_dimension_template_dim.dim_id',
    product_id    BIGINT      NOT NULL COMMENT '品名标识；0 表示模板里这个维度的默认定义，不是 0 表示这个品名另有的定义',
    disclose_mode VARCHAR(16) NOT NULL COMMENT '对上游怎么披露：BANDED 有分段（规格归到规格段，连续的数值只到段），ACTUAL 不分段、按实际取值（管材、板材，G-01）',
    value_source  VARCHAR(24) NOT NULL COMMENT '取值来自哪里：SPEC_LIST 标准规格清单，VALUE_TABLE 标准取值表，PRODUCT_DIM2 按品名配置的公斤段或负差段，MATERIAL_DICT 材质字典，MILL_BRAND_DICT 生产厂家与品牌字典（后两种只记来源，取值不在这个任务的表里）',
    spec_norm     VARCHAR(24) NOT NULL COMMENT '上报的写法怎么归一：EXACT 统一写法以后和清单精确匹配，NUMERIC 数值修约以后和取值表精确匹配，SQUARE_TUBE 方矩管边长（小边在前），NOMINAL_DN 公称口径（外径、英制俗称按对照表），OUTER_DIAMETER 外径，NONE 不归一',
    round_scale   INT         NULL COMMENT '数值修约到几位小数；不是数值的维度为空',
    other_label   VARCHAR(32) NULL COMMENT '不在取值表里的归到哪个成员，如“其他壁厚”；没有这个成员的为空',
    blank_label   VARCHAR(32) NULL COMMENT '没有填的归到哪个成员，如“未填壁厚”“未分段”；没有这个成员的为空',
    updated_by    BIGINT      NOT NULL COMMENT '最后一次变更是谁提交的；初始数据为 0',
    updated_at    DATETIME(3) NOT NULL COMMENT '最后一次变更的时间，按数据库的时钟',
    PRIMARY KEY (dim_id, product_id) CLUSTERED
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '统计维度的定义补充：披露方式、取值来源、归一方式';

-- md_dim_rollup：一个模板的披露层级路径，从最细到品名，一级一行；型材有一级是两个并存的层级（PV-113），那一级两行。
-- 样本不足时沿这条路径逐级往上（PRD 08 第 3.1 节），方向由模板定，用户不能选。
CREATE TABLE md_dim_rollup (
    template_id BIGINT      NOT NULL COMMENT '模板标识',
    level_no    INT         NOT NULL COMMENT '第几级，1 是最细的一级，最后一级是品名',
    branch_no   INT         NOT NULL COMMENT '这一级里的第几个层级，从 1 起；只有并存层级的那一级有第 2 个',
    label       VARCHAR(64) NOT NULL COMMENT '这一级叫什么，如“规格 × 壁厚”',
    dim1_grain  VARCHAR(16) NOT NULL COMMENT '第一维度到多细：VALUE 单一规格或实际取值，BAND 段，ALL 不分（到品名）',
    dim2_grain  VARCHAR(16) NOT NULL COMMENT '第二维度到多细：VALUE 实际取值，BAND 段，ALL 不分，NONE 模板没有第二维度',
    PRIMARY KEY (template_id, level_no, branch_no) CLUSTERED
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '统计维度模板的披露层级路径';
