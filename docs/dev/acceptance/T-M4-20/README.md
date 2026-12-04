# T-M4-20 第一个交付项：真实大小的表上试算耗时（线 7H，2026-12-04）

只是试算：量整张表联立检查在真实大小的表上要多久、有多少张表走退路。没有接进任何出数路径，没有改 `src/main`，披露门槛没有动。
设计文档：`docs/dev/progress/design-region-spec-joint-check.md`。试算代码：`backend/sdp-disclosure/src/test/java/com/sdp/disclosure/jointcheck/`
（`SeedSizes`、`TimingScenarios`、`TimingTrialTest`）。

**表的行、列个数取自仓库里的初始主数据；格子里的企业是构造的，不是真实数据。** 初始主数据是照原型的示例整理的，不是评审过的主数据。
这里的数字只能用来看量级和趋势，不能当作真实数据上的耗时和比例。

## 表的大小从哪里来

`timing-sizes.tsv`（每次构建都写）：`SeedSizes` 直接读迁移脚本里的 INSERT，不连数据库。

| 取的数 | 个数 | 出处 |
|---|---|---|
| 省级 | 34；下面有地级的 31 个 | `deploy/migration/tidb/biz/V46__md_region_seed.sql`，level = 1 |
| 地级 | 342 | 同上，level = 2 |
| 大类 | 9（吨位 8 个，数量 1 个） | `V78__md_category_seed.sql` |
| 品名 | 38（含各大类的“其他品名”）；品名以下有成员的 29 个 | 同上 |
| 各品名在品名以下的成员 | 最细成员 2 至 117 个，见 `timing-sizes.tsv` | `V118__md_dim_seed.sql`：标准规格、标准取值、规格段和段里的规格 |

品名以下的成员树按统计维度模板的披露层级排：管材、板材是“第一维度的取值 → 第一维度 × 第二维度的取值”（都不分段）；建材、其他品类是“规格段 → 规格”；
型材是“规格段 → 规格 → 规格 × 公斤段或负差段”。“其他壁厚”“未填壁厚”“未分段”这些归口的成员没有放进来。
初始数据里实际取值的个数是照原型的示例填的（管材最多 13 个规格 × 9 个壁厚）；真实的会更多，多多少没有依据。
`timing-below-assumed*.tsv` 是把两个维度的取值个数各乘 2、乘 3 的假定档。

## 构造数据是怎么造的

`TimingScenarios`：企业的规模按对数正态取；一家企业在几个最下级地区有货（只到省平均 3 个，到市平均 5 个），越靠前的地区越容易被选中，
所以同一张表里前面的地区稠、后面的地区稀；成员树上自上而下选（第一级每个成员六成、以下各级每个成员五成的可能选中）；选中的每个最细成员、
所在的每个地区以八成的可能有货。三种稠密程度是按“平均每个数据块有几家企业的贡献”反推企业数：

| 稠密程度 | 平均每个数据块 | 有数据的数据块里企业数的中位数 | 有数据的数据块里不到 5 家的比例 |
|---|---|---|---|
| 稀疏 | 1.5 家 | 1 至 2 | 92% 至 99% |
| 中等 | 5 家 | 3 至 4 | 50% 至 76% |
| 稠密 | 15 家 | 10 至 13 | 10% 以内 |

（后两列是只到省的各张表上量出来的范围。）这不是按真实分布拟合的。

## 怎么量的

- 每张表：一个整周期、一个度量；从严口径（假定厂家知道哪些数据块没有数据）；叠在逐对追加屏蔽之上，逐对追加屏蔽隐藏的格子以后各轮保持隐藏
  （`JointCheck.Options.timing`）。搜索的节点数上限 200 万，轮数上限 5,000，和 T-M4-19 的试算一样。
- 一张表超过 10 分钟没有结果就中止这张表，记“超过 600 秒，中止”，不调大。
- 一组最多跑 480 秒（Maven 的锁是各线共用的）；到点以后没有开始的表记“没轮到”。
- 单线程。JVM 堆 512 MB（`backend/pom.xml` 里测试的默认值，没有调大）。机器 4 核、16 GB 内存，各线共用；每个日志开头和结尾记了当时的负载、可用内存和别的在跑的进程。
- “整张表耗时”不含造数据的时间；包含逐对追加屏蔽、列等式和行化简、搜索、挑格子，以及走退路以后的那一次复查。

## 怎么重跑

在 `backend/` 下，排 Maven 的锁，一次一组：

```
flock /tmp/sdp-mvn.lock ./mvnw -B -o -pl sdp-disclosure -am test \
  -Dtest="com.sdp.disclosure.jointcheck.TimingTrialTest#belowProvince" \
  -Djointcheck.timing=below-province -Dsurefire.failIfNoSpecifiedTests=false
```

组名和方法名：`below-province` / `belowProvince`，`below-city` / `belowCity`，`below-assumed` / `belowAssumed`，`product-province` / `productProvince`，
`product-city` / `productCity`，`product-flat` / `productFlat`，`time` / `nationwideByTime`。
可以加的参数：`-Djointcheck.density=sparse,medium,dense`（只跑这几种稠密程度），`-Djointcheck.only=名字的一部分,…`（只跑名字里含这些文字的表），
`-Djointcheck.seeds=N`、`-Djointcheck.firstSeed=N`（种子从几到几），`-Djointcheck.groupSeconds=N`（一组最多跑多久），`-Djointcheck.tableSeconds=N`（一张表最多多久，默认 600）。
结果写在 `backend/sdp-disclosure/target/jointcheck/timing-<组名>.tsv`。不带 `-Djointcheck.timing` 时这些计时的用例都跳过，默认的 `verify` 只多跑两条小的用例（一秒以内）。
随机数的种子是固定的，除耗时和内存以外每次跑出来相同。

## 文件

| 文件 | 怎么来的 |
|---|---|
| `timing-sizes.tsv` | 每次构建都写。从迁移脚本里读出来的各个个数 |
| `timing-below-province-run1.tsv` | 品名以下 × 31 个省。2026-12-04 14:56:59 至 15:05:05 UTC。29 个品名 × 三种稠密程度 × 5 个种子 = 435 张，算完 244 张，191 张没轮到（一组 480 秒到了） |
| `timing-below-city-run1.tsv` | 品名以下 × 342 个地级（全国 → 省 → 市）。15:05:33 至 15:16:04 UTC。174 张里只有稀疏、种子 1 的前 16 个品名有结果，其余没轮到 |

各列的意思见每个文件的第一行。“数据块数” = 最下级地区数 × 最细成员数；“全国以下可见的格子数”不含各地区的品名合计。
