-- 已有的“两项一起改”变更单改成一个申请编号（OQ-282）：随行的一行（最小回补批量）原来另有一个编号，
-- 改成和主的一行（k）一样，并让出编号（change_no_holder 置空）。被让出的那个序号不再用：那一天的序号中间留一个空号，
-- 之后当天再提交的变更按“用掉的个数加一”算出来的号撞上已有的号时，程序往后挪一个再试（ParamChangeService.nextSequence）。
-- 可以重复执行：只挑编号还不一样或者还占着编号的随行的行，改过的行再跑一遍挑不中。没有这样的变更单时一行也不改。
UPDATE param_change companion
    JOIN param_change main_row ON main_row.change_id = companion.pair_id
SET companion.change_no = main_row.change_no,
    companion.change_no_holder = NULL
WHERE companion.pair_id IS NOT NULL
  AND companion.change_id <> companion.pair_id
  AND (companion.change_no_holder IS NOT NULL OR companion.change_no <> main_row.change_no);
