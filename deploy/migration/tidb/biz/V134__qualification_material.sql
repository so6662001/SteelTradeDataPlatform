-- 厂家上传的证明材料（T-M1-08，UP-113）：一个文件一行，文件本身在对象存储里（INT-09），这里只有元信息和对象键。
-- 只插入不修改不删除。哪份申请用了哪个文件、对应材料清单的哪一项，记在 qualification_application_material 里。
-- 对象键里不放企业名称；文件名是企业上传时的名字，只给本企业和审核的运营看。
-- 不是大表。按主键点查。
CREATE TABLE qualification_material (
    material_id      BIGINT       NOT NULL COMMENT '材料标识，雪花',
    enterprise_id    BIGINT       NOT NULL COMMENT '上传企业的企业标识',
    file_name        VARCHAR(200) NOT NULL COMMENT '上传时的文件名',
    content_type     VARCHAR(100) NOT NULL COMMENT '文件类型',
    size_bytes       BIGINT       NOT NULL COMMENT '文件大小，字节',
    sha256           CHAR(64)     NOT NULL COMMENT '文件内容的摘要',
    object_key       VARCHAR(300) NOT NULL COMMENT '对象存储里的键',
    uploaded_by      BIGINT       NOT NULL COMMENT '上传的人的用户标识',
    uploaded_by_name VARCHAR(64)  NOT NULL COMMENT '上传的人的姓名',
    created_at       DATETIME(3)  NOT NULL COMMENT '上传时间',
    PRIMARY KEY (material_id) CLUSTERED,
    KEY idx_qm_enterprise (enterprise_id, material_id)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '厂家资格的证明材料';
