-- 分品类披露粒度已有的配置跟上两条已确认的规则（T-M4-24、T-M4-25）。列的定义在 V280、V281。
-- 一、品名以下层级可组合的地区：现行表里的省、地级市一律改成全国（V182 的起步值是省，热轧板卷是地级市）。
-- 二、品名以下查询的整周期：现行表里等于全平台默认值起步值（旬）的改成“不单独设”（空）。V190 以后九个大类都是旬，
--     所以都变成不单独设、跟默认值；运营改成了月、季、年的大类保持单独设，不动。
-- 这两处改动都不改变实际执行的结果，在哪个时点执行都一样：
--     地区——程序给出的“实际执行的”固定是全国，不看这一列；
--     整周期——旬是最细的一档，单独设成旬和不单独设，实际执行的都等于全平台默认值（取两者里更粗的）。
-- 变更历史不改：版本表里只改“还停在起步值的大类”的 0 版（它是种子数据，要和现行表保持一致，做法同 V190）；
-- 生效过变更的大类（版本号大于 0），它在版本表里的各个版本（包括 0 版）、变更单 param_change、
-- 参数中心的现行内容 param_rule_effective 都不动。这样的大类现行表这一行会和它最新的一版不完全一样
-- （地区写着全国、版本里写着省），要对齐由运营提交一条变更、另一个人复核。
-- 先改版本表（它要对着现行表判断“还停在起步值”），再改现行表。只改需要改的行，所以可以重复执行。
UPDATE disclosure_granularity_version v
JOIN disclosure_granularity c ON c.category_code = v.category_code
SET v.sub_product_region = 'NATIONAL',
    v.whole_period = CASE WHEN v.whole_period = 'TEN_DAY' THEN NULL ELSE v.whole_period END
WHERE v.version_no = 0 AND c.version_no = 0
  AND (v.sub_product_region <> 'NATIONAL' OR v.whole_period = 'TEN_DAY');

UPDATE disclosure_granularity
SET sub_product_region = 'NATIONAL',
    whole_period = CASE WHEN whole_period = 'TEN_DAY' THEN NULL ELSE whole_period END,
    updated_at = NOW(3)
WHERE sub_product_region <> 'NATIONAL' OR whole_period = 'TEN_DAY';
