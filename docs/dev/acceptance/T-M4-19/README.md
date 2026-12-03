# T-M4-19 试算结果（线 7H，2026-12-03）

设计文档：`docs/dev/progress/design-region-spec-joint-check.md`。试算代码：`backend/sdp-disclosure/src/test/java/com/sdp/disclosure/jointcheck/`
（只在测试目录，没有改 `src/main`）。

**所有数字都来自构造的随机数据，不是种子数据，也不是真实数据。** 只能用来看量级、趋势和比较几种做法，不能当作真实数据上的比例。

## 怎么重跑

在 `backend/` 下，按 `RULES-BATCH7.md` 第 3 节排队：

```
flock /tmp/sdp-mvn.lock ./mvnw -B -o -pl sdp-disclosure -am test \
  -Dtest="com.sdp.disclosure.jointcheck.*Test" -Dsurefire.failIfNoSpecifiedTests=false
```

这一条跑常跑的用例（三四十秒），写出下面标“常跑”的文件。标“按需”的几组要另外指定，可以一次指定几组：

```
flock /tmp/sdp-mvn.lock ./mvnw -B -o -pl sdp-disclosure -am test \
  -Dtest="com.sdp.disclosure.jointcheck.JointMeasurementTest#province40+province160+city+diag" \
  -Djointcheck.measure=province40,province160,city,diag -Dsurefire.failIfNoSpecifiedTests=false
```

大扫描是 `-Dtest="…JointMeasurementTest#sweepFull_howOftenPairwiseLeavesAGap" -Djointcheck.measure=sweep`。
结果写在 `backend/sdp-disclosure/target/jointcheck/`，这个目录里的文件是从那里抄过来的。随机数的种子是固定的，除耗时以外每次跑出来相同
（例外：大扫描每张表有 10 秒的时间上限，机器忙的时候“超时没跑完”的张数会多，这些表不计入各列，合计会跟着变）。

## 构造数据是怎么造的

- 品名以下的表（`Scenarios.random`）：给定省数、每省的市数、规格数、壁厚数、企业数。企业的规模按对数正态取；企业在哪些地区有货向靠前的地区倾斜；
  每家企业各规格、各壁厚有没有货独立随机。“31省x40格，200家”是 31 个省、8 个规格 × 5 个壁厚、200 家企业。
- 品名一级的表（`ProductLevelProbeTest`）：每个格子有两成的可能没有数据，否则从 14 家企业里随机取 1 至 9 家，每家的量在 1 至 200 之间。
  有意往格子里企业少的方向造。
- 对标页的探查（`BenchmarkProbeTest`）：精确的那一条是手写的六家企业、三天；取整的那一条每家每天的近 7 日日均销量在各自规模上下 25% 内独立浮动，
  库存是规模的 8 至 20 倍。每天独立浮动比真实的 7 日均值波动大，误差只能看量级。对标的后端（T-M5-11）没有开发，这是对页面规格的探查。
- 销售大区的探查（`SalesRegionVisibleMembersProbeTest`）：“企业少”的格子和品名一级的表一样；“企业多一些”是一成的格子没有数据，其余 3 至 12 家（从 20 家里取）。
  省、全国的数先做整张表联立检查（`CrossTable.repair`）；大区是随机取的 2 至 4 个省。“另一个周期”是另外独立造的一张同样大小的表。
- 参数：k = 5，优势度 50% 和 80%，上卷保留成员数 3，和别的测试用的一样；没有改任何门槛。

## 文件

| 文件 | 常跑还是按需 | 内容 |
|---|---|---|
| `measurement-small.tsv` | 常跑 | 三种做法（做法 A、逐对追加屏蔽、联立检查）在 12 张小表上的对比；联立检查分三种口径 |
| `pairwise-gap-sweep-small.tsv` | 常跑 | 逐对追加屏蔽之后有缺口的表有多少：3、6 个省，两种形状，80 至 320 家，每行 30 张 |
| `audit-crosscheck.txt` | 常跑 | 两种搜法（全部列一遍、只找不满足门槛的）在 120 张中等大小的表上逐张比对的张数 |
| `product-level-enumeration.tsv` | 常跑 | 品名一级随机小表的枚举：两种读法 × 两种口径 × 五种形状，各 2,000 张里能算出不够门槛的合计的表数 |
| `product-level-first-leaks.txt` | 常跑 | 上面每种情形碰到的第一张表：表的样子和算出来的那个合计。带企业数，是构造数据 |
| `product-level-repair.tsv` | 常跑 | 同样的随机表上：再做联立检查以后少多少格子；格子全部不显示的表；只出一个方向的合计时的对照 |
| `benchmark-two-viewers.tsv` | 常跑 | 下游行业对标页的探查（14:24 UTC 补的，`BenchmarkProbeTest`）：按原型的口径（群体不含本企业、只给比率和指数、显示到一位小数），两家互相知道对方数据的上传企业用 23 天的数解“群体里其余各家”的销量合计、库存合计，四种构造的群体各 200 组的相对误差 |
| `sales-region-visible-members.tsv` | 常跑 | 销售大区“只能由可见的省、市组成”的探查（15:05 UTC 以后补的，`SalesRegionVisibleMembersProbeTest`）：6 省 × 4 品名、每张 3 个可以重叠的大区，两种数据 × 两种口径各 300 张；七种“大区这一格出不出数”的判法下，出数的格子数、其中不能由已发布的数算出的格子数、加进大区的数以后能算出不够门槛的合计的表数。判法的名字是代码里的枚举名，含义见设计文档第 8.10 节的表（顺序相同） |
| `measurement-province40.tsv` | 按需 `province40` | 31 省 × 40 格，100 至 2,000 家，各 3 张 |
| `measurement-province160.tsv` | 按需 `province160` | 31 省 × 160 格，600 至 6,000 家，各 2 张 |
| `measurement-city.tsv` | 按需 `city` | 省、市三级：10 省 × 5 市 × 40 格；31 省 × 10 市 × 40 格 |
| `pairwise-gap-sweep-full.tsv` | 按需 `sweep` | 大扫描：3、6、10 个省，四种形状，40 至 320 家，每行 40 张，共 1,920 张；每张每种口径 10 秒上限 |
| `diag.txt` | 按需 `diag` | 几张慢的表每一轮的耗时、搜索的节点数、查出的问题和挑的格子 |
| `diag-0902-node-cap-20m.txt` | 不再跑 | 09:02 UTC 的一次诊断里把节点数上限调到 2,000 万的两种情形的节选（第三种 512 MB 的堆不够，没有结果） |
| `measurement-province40-exhaustive.tsv` | 不再跑 | 08:17 UTC 用“全部列一遍”的搜法跑 31 省 × 40 格：每张 60 秒都没有跑完。留着是为了说明为什么换搜法 |
| `repair-rule-variants.md` | — | 修补时挑格子前后用过的五种办法各自的数字；设计文档第 6.2 节写的是第五种 |

列名里的“从严”是假定厂家知道哪些格子没有数据，“只凭发布的数”是不假定；“全国以下可见”是省、市品名以下单独显示的格子数；
“退到A”是这张表查不完或者修不动，省、市品名以下全部不显示；“超时没跑完”是试算给每张表设的时间上限（60 秒或 10 秒）到了，
这是试算的上限，不是设计的一部分（设计里的上限按节点数和轮数）。`measurement-*.tsv` 里“逐对之后还能算出的问题数”是 2147483647 的那一行表示等式组太大、没法查。
