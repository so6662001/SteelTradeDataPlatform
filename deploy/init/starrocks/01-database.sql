-- 分析库（StarRocks）的库。见 docs/dev/architecture.md 第 3.1 节。
-- 可以重复执行。分析库里只有事实库，明细不进分析库。

CREATE DATABASE IF NOT EXISTS sdp_fact;

SET GLOBAL time_zone = 'Asia/Shanghai';
