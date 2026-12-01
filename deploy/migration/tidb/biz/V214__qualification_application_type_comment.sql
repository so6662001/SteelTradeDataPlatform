-- 资格申请的类型多了一种“资格变更”（T-M1-09）：厂家申请增加资格大类时建的申请，只含要增加的大类，
-- 审核通过以后不直接改资格，由可见范围变更单（scope_change）复核、到生效日再登记。
-- V131 已经执行过不能改，这里只把列注释补上；列的类型和取值的写法不变。
ALTER TABLE qualification_application
    MODIFY COLUMN type VARCHAR(16) NOT NULL COMMENT '类型：FIRST 首次申请，RENEWAL 到期复核，CHANGE 资格变更（增加资格大类）';
