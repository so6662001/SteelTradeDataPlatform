-- 分品类披露粒度的起步值：品名以下查询的整周期，所有大类都改成旬（需求文档 V0.14，业务方 2026-12-01 确认 N-89 的这一问）。
-- V182 写的起步值是月、只有热轧板卷是旬，那是需求文档 V0.13 的推断。V182 已经在各个环境执行过，不能改，所以另加这一个脚本。
-- 只改还停在起步值（版本号 0、没有生效过任何变更）的大类：现行表和版本表里版本号 0 的那一行一起改。
-- 运营已经提交变更并生效过的大类（版本号大于 0）不动，它的历史版本也不动，要改由运营在平台运营后台提交变更、另一个人复核。
-- 其余四项（最细地区、最细时间、规格层级、品名以下可组合的最细地区）不变。
-- 先改版本表（它要对着现行表判断“还停在起步值”），再改现行表。
UPDATE disclosure_granularity_version v
JOIN disclosure_granularity c ON c.category_code = v.category_code
SET v.whole_period = 'TEN_DAY'
WHERE v.version_no = 0 AND c.version_no = 0 AND v.whole_period = 'MONTH';

UPDATE disclosure_granularity
SET whole_period = 'TEN_DAY', updated_at = NOW(3)
WHERE version_no = 0 AND whole_period = 'MONTH';
