-- 已有的“两项一起改”变更单改成一个申请编号（OQ-282）：随行的一行（最小回补批量）原来另有一个编号，
-- 改成和主的一行（k）一样，并让出编号（change_no_holder 置空）。被让出的那个序号不再回收，当日后面的编号照旧往下排。
-- 可以重复执行：改过的行编号已经一样、标记已经为空，再跑一遍不变。没有这样的变更单时一行也不改。
UPDATE param_change companion
    JOIN param_change lead ON lead.change_id = companion.pair_id
SET companion.change_no = lead.change_no,
    companion.change_no_holder = NULL
WHERE companion.pair_id IS NOT NULL
  AND companion.change_id <> companion.pair_id;
