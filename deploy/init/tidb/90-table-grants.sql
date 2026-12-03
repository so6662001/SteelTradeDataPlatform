-- 交易库（TiDB）的表级授权。见 docs/dev/architecture.md 第 3.2 节。
-- 在迁移之后执行（表要先建出来），由 deploy/env.sh 用管理员执行。可以重复执行。
-- 账号在 02-accounts.sql 里每次都是先删再建，所以这里只写授予，不用写收回。
--
-- 写法约定：一条 GRANT 写在一行里，对象写成 库名.表名。
-- deploy/env.sh check 会把每个应用账号实际的授权和 02-accounts.sql、本文件逐条对照，多一条少一条都报失败；
-- 后端的 SdpAppMatrixTest 也读这个文件，检查授权没有超出代码规则允许的库。
--
-- 只授业务确实需要的表和操作，不为了方便整库授权。审计库不在这里授任何权限。

-- 雪花标识的机器号租约表：六个应用都要占用和续租机器号。只给查询、插入、更新，不给删除。
-- sdp_biz 账号对业务库已有库级读写权限，不用再授。
GRANT SELECT, INSERT, UPDATE ON sdp_biz.sys_worker_lease TO 'sdp_gateway'@'%';
GRANT SELECT, INSERT, UPDATE ON sdp_biz.sys_worker_lease TO 'sdp_processor'@'%';
GRANT SELECT, INSERT, UPDATE ON sdp_biz.sys_worker_lease TO 'sdp_aggregator'@'%';
GRANT SELECT, INSERT, UPDATE ON sdp_biz.sys_worker_lease TO 'sdp_upstream'@'%';
GRANT SELECT, INSERT, UPDATE ON sdp_biz.sys_worker_lease TO 'sdp_downstream'@'%';

-- 双身份账号当前所在的端（T-M0-05）：上游查询服务、下游业务服务每个请求要读它来判断登录的人在哪一端，只给查询。
-- 写入只发生在业务后台的切换身份接口，sdp_biz 账号对业务库已有库级读写权限，不用再授。
GRANT SELECT ON sdp_biz.identity_active_portal TO 'sdp_upstream'@'%';
GRANT SELECT ON sdp_biz.identity_active_portal TO 'sdp_downstream'@'%';

-- 通知组件的发件箱（T-M0-11）：上游查询服务、下游业务服务、数据处理服务要在自己的业务事务里发布通知事件，
-- 发布就是往发件箱里插一行，所以只给插入；不给查询、更新、删除，也不给通知组件的其他表任何权限。
-- 发件箱的读和删、其余六张 notify_ 表的读写只发生在业务后台（投递和发送在那里跑），sdp_biz 账号已有库级读写权限。
-- 开放接入网关、每日聚合服务不授：这两个应用现在不发布通知，要发布时再定（见 backend/README.md 的“通知组件”一节）。
GRANT INSERT ON sdp_biz.notify_outbox TO 'sdp_upstream'@'%';
GRANT INSERT ON sdp_biz.notify_outbox TO 'sdp_downstream'@'%';
GRANT INSERT ON sdp_biz.notify_outbox TO 'sdp_processor'@'%';

-- 平台参数此刻生效的取值（T-M0-12 参数中心）：网关和数据处理要读接入参数，上游查询服务要读披露和价格参数，
-- 下游业务服务要读报送达标、无库存经营标记这些参数，只给查询。表里是平台自己定的参数，不是任何一家企业的数据。
-- 参数的变更单（param_change）和规则型变更的内容（param_rule_effective）不授给这四个账号：
-- 变更的提交、复核、生效只在业务后台做（sdp_biz 账号对业务库已有库级读写权限）；聚合服务的账号对业务库整库只读，不用再授。
GRANT SELECT ON sdp_biz.param_effective TO 'sdp_gateway'@'%';
GRANT SELECT ON sdp_biz.param_effective TO 'sdp_processor'@'%';
GRANT SELECT ON sdp_biz.param_effective TO 'sdp_upstream'@'%';
GRANT SELECT ON sdp_biz.param_effective TO 'sdp_downstream'@'%';

-- 下游企业的板块状态（T-M1-07，SM-04）：开放接入网关每次收数据要先看这家企业的板块状态，已暂停、退出冷静期、已退出的拒收。
-- 只给网关查询这一张表（按企业标识的主键点查，表里只有状态、版本号和几个时间，没有企业名称和信用代码）；企业档案、状态变更事件、购买主体都不给。
-- 改状态只发生在业务后台，sdp_biz 账号对业务库已有库级读写权限，不用再授。别的账号这一批还没有真的去读，先不授。
GRANT SELECT ON sdp_biz.enterprise_downstream_status TO 'sdp_gateway'@'%';

-- 下游企业的限流配额（T-M1-12，OP-03）：开放接入网关受理上传时要读这家企业的限流配额（按企业标识的主键点查）。
-- 只给网关查询这一张表：表里只有每分钟调用上限、单批最大行数、版本号和两个时间，没有企业名称，也没有调整原因和调整人（那些在审计里）。
-- 调整只发生在业务后台，sdp_biz 账号对业务库已有库级读写权限，不用再授。网关真正去读是 M2 的事，这里先把授权备好。
GRANT SELECT ON sdp_biz.enterprise_ingest_quota TO 'sdp_gateway'@'%';

-- 下游准入与入驻（T-M1-10）：下游企业在下游经销端自己提交准入申请、确认协议、看入驻进度，这些读写发生在下游业务服务。
-- 五张表都只按登录企业自己的企业标识读写（代码里企业标识只取登录态），各表只给用得到的操作，都不给删除：
--   准入申请：查询、插入（第一次提交）、更新（退回补充或登记意向以后重新提交）；
--   申报的经营大类：查询、插入（每次提交插入一组新的行，不改旧的）；
--   协议版本：只查询（版本由平台登记）；
--   协议签署记录：查询、插入（在线确认插入一行，不改不删）；
--   入驻步骤进度：查询、插入（提交申请时“企业认证”一步开始、确认协议时“签署协议”一步完成，都是插入新行）。
--     不给更新：把已经开始的步骤改成完成，现在只发生在业务后台（准入通过时）。以后别的入驻步骤要在下游业务服务里
--     从“进行中”改到“已完成”时，由那个任务加 UPDATE。
-- 审核、放回待审核、通知“可以接入”只发生在业务后台，sdp_biz 账号对业务库已有库级读写权限，不用再授。
GRANT SELECT, INSERT, UPDATE ON sdp_biz.downstream_admission TO 'sdp_downstream'@'%';
GRANT SELECT, INSERT ON sdp_biz.downstream_admission_category TO 'sdp_downstream'@'%';
GRANT SELECT ON sdp_biz.agreement_version TO 'sdp_downstream'@'%';
GRANT SELECT, INSERT ON sdp_biz.agreement_signing TO 'sdp_downstream'@'%';
GRANT SELECT, INSERT ON sdp_biz.enterprise_onboarding_step TO 'sdp_downstream'@'%';

-- 品类树的大类表（T-M1-01；合并 T-M1-10 时加）：下游企业申报经营大类时，下游业务服务要问品类树“有哪些大类能申报、
-- 在不在受理范围内、是不是钢材”，只给查询这一张表。表里是平台自己维护的主数据，不是任何一家企业的数据。
-- 品名、规格模板、换算、兼容性规则这些表下游业务服务现在用不到，不授；用到时由那个任务加。
GRANT SELECT ON sdp_biz.md_category TO 'sdp_downstream'@'%';

-- 上架、画像与经营大类（T-M1-11）：下游企业在下游经销端自己选上架方式、确认画像、申报经营大类、看变更记录，这些读写发生在下游业务服务。
-- 都只按登录企业自己的企业标识读写（代码里企业标识只取登录态），各表只给用得到的操作，都不给删除：
--   上架情况：查询、插入（第一次选择上架方式）、更新（申请、换方式、改为不上架，带条件更新）；
--   指定厂家的名单：查询、插入、更新（名单整份替换：旧的标成不在名单里，新的写进来，不删行）；
--   画像的各个版本：查询、插入（每确认一次插入一版）、更新（只改状态：前一版变成“已被取代”）；
--   经营大类申报：查询、插入、更新（只改结束时间：去掉的大类到下一个数据池调整周期结束）；
--   变更记录：查询、插入（只插入，不改不删）；
--   规模档现行分界值的副本：只查询（业务后台在分界值生效时抄写）。
-- 匿名编号表、申报核对表不给：实名和编号的对应关系只在平台内部，核对结果只给运营看，都只有业务后台读写。
-- 审核、运营下架、退出时自动下架只发生在业务后台，sdp_biz 账号对业务库已有库级读写权限，不用再授。
GRANT SELECT, INSERT, UPDATE ON sdp_biz.listing TO 'sdp_downstream'@'%';
GRANT SELECT, INSERT, UPDATE ON sdp_biz.listing_target TO 'sdp_downstream'@'%';
GRANT SELECT, INSERT, UPDATE ON sdp_biz.listing_profile_version TO 'sdp_downstream'@'%';
GRANT SELECT, INSERT, UPDATE ON sdp_biz.listing_category_declaration TO 'sdp_downstream'@'%';
GRANT SELECT, INSERT ON sdp_biz.listing_change_log TO 'sdp_downstream'@'%';
GRANT SELECT ON sdp_biz.listing_scale_band TO 'sdp_downstream'@'%';
-- 上架要读的两张已有的表（T-M1-11 新加的授权，只给查询）：
--   板块状态：申请上架时要看企业是不是已经退出或在退出冷静期（按企业标识的主键点查，表里只有状态、版本号和几个时间）；
--   购买主体：企业选“只对指定厂家可见”时要列出可以指定的厂家、核对名单里的每一家是不是有效的购买主体
--     （表里是购买主体的标识、类型、名称、本部企业的标识、状态，没有关联企业的明细；关联企业表不给）。
GRANT SELECT ON sdp_biz.enterprise_downstream_status TO 'sdp_downstream'@'%';
GRANT SELECT ON sdp_biz.buyer TO 'sdp_downstream'@'%';
--   行政区划字典：画像里的所在地要列出省、市供企业选，并核对选的是不是启用的地级（字典是公开的国家标准代码，只给查询）。
GRANT SELECT ON sdp_biz.md_region TO 'sdp_downstream'@'%';

-- 厂家资格认证（T-M1-08，SM-01）：厂家在上游厂家端自己提交资格申请、上传证明材料、看资格状态，
-- 上游查询服务还要在每个请求上看这家企业有没有有效的资格（资格前置，按企业标识点查）。这些读写发生在上游查询服务。
-- 九张表都只按登录企业自己的企业标识读写（代码里企业标识只取登录态），各表只给用得到的操作，都不给删除：
--   厂家资格：查询、插入（第一次提交时建一行）、更新（提交以后状态变成待初审）；
--   资格申请：查询、插入（首次申请、重新申请、到期复核各建一份）、更新（要求补充以后重新提交）；
--   申报的大类、申报的品牌、申请用到的材料：查询、插入（每次提交插入一组新的行，不改旧的）；
--   证明材料：查询、插入（上传一份插入一行，不改不删）；
--   审核记录：查询、插入（提交时记一条）；
--   登记的资格大类、材料清单配置：只查询（登记只发生在复核通过时，清单由运营配置）。
-- 初审、复核、暂停、恢复、撤销、到期处理、清单配置只发生在业务后台，sdp_biz 账号对业务库已有库级读写权限，不用再授。
-- 企业档案、购买主体、集团归并的表不给上游查询服务：可见范围在这个应用里只算企业自己的资格大类（见 backend/README.md）。
GRANT SELECT, INSERT, UPDATE ON sdp_biz.mill_qualification TO 'sdp_upstream'@'%';
GRANT SELECT, INSERT, UPDATE ON sdp_biz.qualification_application TO 'sdp_upstream'@'%';
GRANT SELECT, INSERT ON sdp_biz.qualification_application_category TO 'sdp_upstream'@'%';
GRANT SELECT, INSERT ON sdp_biz.qualification_application_brand TO 'sdp_upstream'@'%';
GRANT SELECT, INSERT ON sdp_biz.qualification_material TO 'sdp_upstream'@'%';
GRANT SELECT, INSERT ON sdp_biz.qualification_application_material TO 'sdp_upstream'@'%';
GRANT SELECT ON sdp_biz.qualification_category TO 'sdp_upstream'@'%';
GRANT SELECT, INSERT ON sdp_biz.qualification_review TO 'sdp_upstream'@'%';
GRANT SELECT ON sdp_biz.qualification_material_item TO 'sdp_upstream'@'%';

-- 品类树（T-M1-01；T-M1-08 加）：厂家申报资格品类和自产品名时，上游查询服务要问品类树“有哪些大类、各有哪些品名、
-- 在不在受理范围内、是不是钢材”。品类树是一次读出整棵（大类、品名、品名配置、统计维度模板和模板的维度），所以这五张表
-- 只给查询。表里是平台自己维护的主数据，不是任何一家企业的数据。换算、兼容性规则、变更记录现在用不到，不授。
GRANT SELECT ON sdp_biz.md_category TO 'sdp_upstream'@'%';
GRANT SELECT ON sdp_biz.md_product TO 'sdp_upstream'@'%';
GRANT SELECT ON sdp_biz.md_product_config TO 'sdp_upstream'@'%';
GRANT SELECT ON sdp_biz.md_dimension_template TO 'sdp_upstream'@'%';
GRANT SELECT ON sdp_biz.md_dimension_template_dim TO 'sdp_upstream'@'%';

-- 厂家资格的可见范围在上游查询服务里按集团取并集（T-M1-08 交付项 3，OQ-139）：上游的可见范围等于有效资格大类，
-- 集团主体取各成员企业有效资格大类的并集。谁和谁是一家记在购买主体和集团归并关系这两张表里，上游查询服务要按登录企业的
-- 企业标识查“它在哪个购买主体里、这个购买主体有哪些已生效的成员”，所以给这两张表只读：
--   购买主体：按购买主体标识、按本部企业标识点查（走主键和唯一索引）；
--   集团归并关系：按企业标识查它没结束的那一条、按购买主体标识列已生效的成员。
-- 只给查询，不给写。代码里只有 QualificationScopeQueries 经 BuyerQueries 读这两张表，企业标识只取登录态，读出来的只用来
-- 定“算哪几家的资格大类”，不出现在任何接口的返回里。企业档案、板块状态、状态变更事件仍然不给上游查询服务。
-- 上面“厂家资格认证”一段里说的“购买主体、集团归并的表不给上游查询服务”以这里为准。
GRANT SELECT ON sdp_biz.buyer TO 'sdp_upstream'@'%';
GRANT SELECT ON sdp_biz.buyer_member TO 'sdp_upstream'@'%';

-- 画像里的代理品牌、指定厂家时的大类重合提示（T-M1-11 交付项 2，OQ-162）：这两样都在下游业务服务里，
-- 由经销企业的企业管理员填画像、选“只对指定厂家可见”的名单时用到。四张表都只给查询：
--   品牌：画像里的代理品牌要列出可以选的品牌、核对选的品牌存在而且启用、显示品牌名称。只读品牌这一张表
--     （BrandNameQueries），生产厂家、品牌适用的大类、别名三张表用不到，不给。品牌字典是平台自己维护的主数据。
--   集团归并关系、厂家资格、登记的资格大类：选厂家时要提示“这家厂家的资格大类和本企业的经营大类有没有重合”
--     （没有重合的厂家放进名单也看不到本企业）。一个购买主体的资格大类是它各成员企业有效资格大类的并集，所以要按购买主体
--     查已生效的成员（集团归并关系）、按成员的企业标识查资格是不是已通过且在有效期内（厂家资格）、查登记的大类（资格大类）。
--     代码里只有 QualificationScopeQueries.categoryCodesOfBuyers 读这三张表，读出来的只用来算“有没有重合”这一个是或否，
--     厂家的资格大类、状态、成员关系都不出现在接口的返回里。资格申请、申报、证明材料、审核记录各表用不到，不给。
-- 上面“上架要读的两张已有的表”一段里说的“关联企业表不给”以这里为准。
GRANT SELECT ON sdp_biz.md_brand TO 'sdp_downstream'@'%';
GRANT SELECT ON sdp_biz.buyer_member TO 'sdp_downstream'@'%';
GRANT SELECT ON sdp_biz.mill_qualification TO 'sdp_downstream'@'%';
GRANT SELECT ON sdp_biz.qualification_category TO 'sdp_downstream'@'%';

-- 接入应用、密钥与沙箱（T-M2-01）：下游企业在下游经销端自己创建应用、轮换密钥、维护 IP 白名单、停用启用、看调用日志，
-- 这些读写发生在下游业务服务。三张表都只按登录企业自己的企业标识读写（代码里企业标识只取登录态），各表只给用得到的操作，都不给删除：
--   应用：查询、插入（创建）、更新（改状态、改白名单，都是带版本号条件的更新）；
--   密钥：查询、插入（创建应用和轮换时各插入一把）、更新（轮换时把旧密钥标成并行期里的；从轮换中停用时让旧密钥失效并清掉密文）。
--     表里存的是主密钥加密后的密文，没有明文；
--   调用日志：只查询（企业看自己近 30 天的日志）。日志由谁写、写入的授权给谁，由 T-M2-02（开放接入网关）定。
-- 平台运营的查看与停用启用、并行期到时让旧密钥失效只发生在业务后台，sdp_biz 账号对业务库已有库级读写权限，不用再授。
-- 开放接入网关要读应用和密钥来验签，这一批没有给 sdp_gateway 加授权，留给 T-M2-02（见 backend/README.md“接入应用、密钥与沙箱”）。
GRANT SELECT, INSERT, UPDATE ON sdp_biz.access_app TO 'sdp_downstream'@'%';
GRANT SELECT, INSERT, UPDATE ON sdp_biz.access_app_secret TO 'sdp_downstream'@'%';
GRANT SELECT ON sdp_biz.access_call_log TO 'sdp_downstream'@'%';

-- 下游经销端“ERP 接口接入”页显示本企业的限流配额（T-M2-01，PG-D02）：要显示的是这家企业现在生效的配额，
-- 运营单独调过的（T-M1-12）就得读配额表，否则企业在自己的页面上看到的是平台默认值，和实际执行的不一样。
-- 只给下游业务服务查询这一张表（按登录企业自己的企业标识做主键点查，代码里企业标识只取登录态）：表里只有每分钟调用上限、
-- 单批最大行数、版本号和两个时间，没有企业名称，也没有调整原因和调整人。不给插入、更新、删除：调整只发生在业务后台。
GRANT SELECT ON sdp_biz.enterprise_ingest_quota TO 'sdp_downstream'@'%';

-- 上传设置与粒度（T-M2-03）：下游企业的企业管理员在下游经销端“上传设置”页按来源系统切换上传粒度（行级、日汇总）、
-- 撤销还没生效的切换、看切换记录，这些读写发生在下游业务服务。只按登录企业自己的企业标识读写（代码里企业标识只取登录态）。
-- 粒度切换表：查询、插入（提交一次切换）、更新（撤销，带“待生效而且还没到生效业务日期”条件的更新）；不给删除。
-- 到生效业务日期把切换标成已生效的定时任务只在业务后台跑，sdp_biz 账号对业务库已有库级读写权限，不用再授。
-- 页面上的来源系统取自接入应用表，下游业务服务对它的查询权限 T-M2-01 已经给了。
-- 开放接入网关按业务日期取粒度、给 ERP 查上传设置要读这张表，这一批没有给 sdp_gateway 加授权，
-- 留给网关接这个接口的时候加（见 backend/README.md“上传设置与粒度”）。
GRANT SELECT, INSERT, UPDATE ON sdp_biz.upload_grain_switch TO 'sdp_downstream'@'%';

-- 开放接入网关（T-M2-02）：
--   网关验签要读应用（状态、环境、IP 白名单、版本号）和密钥（主密钥加密后的密文，网关用主密钥解开后只放在内存里）。
--     两张表都只给查询，代码里只有 sdp-access 的 AccessCredentialReader 读（按应用标识点查、按应用的内部标识查它的密钥）。
--     网关对业务库仍然只读：不给插入、更新、删除，调用日志表不给任何权限。
--   调用日志由网关攒批发到消息队列，数据处理服务收下来写进调用日志表（AccessCallLogWriter），所以写入的授权给 sdp_processor。
--     只给插入：日志只追加，数据处理服务不读、不改、不删它。
GRANT SELECT ON sdp_biz.access_app TO 'sdp_gateway'@'%';
GRANT SELECT ON sdp_biz.access_app_secret TO 'sdp_gateway'@'%';
GRANT INSERT ON sdp_biz.access_call_log TO 'sdp_processor'@'%';

-- 可见范围变更（T-M1-09，SM-02）：厂家在上游厂家端自己提交“减少资格大类”“增加资格大类”的变更单、撤回、看自己的变更单，
-- 这些读写发生在上游查询服务。三张表都只按登录企业自己的企业标识读写（代码里企业标识只取登录态），各表只给用得到的操作，都不给删除：
--   变更单：查询、插入（提交时建一张）、更新（撤回，是带原状态条件的更新）；
--   变更单的大类：查询、插入（提交时每个大类一行）、更新（撤回时把“这家企业的这个大类正被没办完的变更单占着”的标记放开）；
--   操作记录：查询、插入（提交、撤回各记一条），不改不删。
-- 增加资格大类时建的“资格变更”申请写的是厂家资格认证的那几张表，上面 T-M1-08 的授权已经够用，没有再加。
-- 复核、运营发起的减少、到生效日执行、监控只发生在业务后台，sdp_biz 账号对业务库已有库级读写权限，不用再授。
-- 范围外请求的日计数表（scope_out_request_daily）现在没有哪个应用往里写，谁都没授；等上游查询、导出、开放接口接上记录入口时，
-- 由接入的任务给各自的账号加这张表的插入、更新。
GRANT SELECT, INSERT, UPDATE ON sdp_biz.scope_change TO 'sdp_upstream'@'%';
GRANT SELECT, INSERT, UPDATE ON sdp_biz.scope_change_category TO 'sdp_upstream'@'%';
GRANT SELECT, INSERT ON sdp_biz.scope_change_record TO 'sdp_upstream'@'%';

-- 上传设置查询接进开放接入网关（T-M2-03 第二步）：ERP 调 GET /openapi/v1/settings 查这个应用对应的来源系统现在的上传粒度、
-- 生效业务日期、还没有生效的切换。网关要读粒度切换表；来源系统取自接入应用表，网关对它的查询权限 T-M2-02 已经给了。
-- 只给查询：代码里只有 sdp-access 的 UploadSettingGatewayReader 经查询服务读（按验签通过的应用的企业、环境、来源系统查）。
-- 网关对业务库仍然只读：不给插入、更新、删除。
GRANT SELECT ON sdp_biz.upload_grain_switch TO 'sdp_gateway'@'%';

-- 规格写法声明（T-M2-03 第二步，PRD V1.3 的 US-D36）：经销企业在“上传设置”页声明焊管、镀锌管只写数值的规格报的是什么。
-- 下游业务服务要读写声明表 spec_writing_declaration（迁移 V231）：查询（看现在的声明、变更记录）、插入（改声明，一次变更一行）。
-- 不给更新、删除：旧的变更记录不改不删。上游查询服务、开放接入网关都不给：声明不对上游披露，也不出现在开放接口里。
-- 数据处理服务以后做规格归一（T-M2-09）要读这张表时，由那个任务加它的查询授权。
GRANT SELECT, INSERT ON sdp_biz.spec_writing_declaration TO 'sdp_downstream'@'%';

-- 字典下发接进开放接入网关（T-M1-06 第二步）：ERP 调 GET /openapi/v1/dicts/{type} 拉九种字典，网关要读字典用到的 23 张主数据表。
--   只给查询：代码里只有 sdp-masterdata 的 JdbcDictSourceStore 读（整张小表一次读出来，装配好以后放缓存），
--   网关自己的代码只能用字典查询的入口（架构规则管着）。网关对业务库仍然只读：不给插入、更新、删除。
--   字典的版本记录表 md_dict_version_log、主数据变更单的表不给：下发字典用不到。
--   两张表按列给（TiDB 的列级授权实测生效：没有授权的列读、筛选、排序都会被拒绝）：
--     md_brand 不给“品牌归哪家企业”的三列（owner_enterprise_id、owner_basis、link_note）和操作人、时间这几列，
--       只给下发要用的五列。品牌和企业的关联不下发，网关也读不到。
--     md_dim_std_alias 只给下发要用的四列。这张表里有只对一家企业起作用的别名（enterprise_id 不是 0 的行），
--       授权管不到行：靠代码里的条件 enterprise_id = 0 只读对全部企业起作用的行（有测试盯着）。
--   列级授权的列要按字母顺序写：SHOW GRANTS 是按字母顺序给的，deploy/env.sh check 逐条对照时才对得上。
GRANT SELECT ON sdp_biz.md_dict_version TO 'sdp_gateway'@'%';
GRANT SELECT ON sdp_biz.md_region_sync TO 'sdp_gateway'@'%';
GRANT SELECT ON sdp_biz.md_category TO 'sdp_gateway'@'%';
GRANT SELECT ON sdp_biz.md_product TO 'sdp_gateway'@'%';
GRANT SELECT ON sdp_biz.md_dimension_template TO 'sdp_gateway'@'%';
GRANT SELECT ON sdp_biz.md_dimension_template_dim TO 'sdp_gateway'@'%';
GRANT SELECT ON sdp_biz.md_product_unit_conv TO 'sdp_gateway'@'%';
GRANT SELECT ON sdp_biz.md_dim_def TO 'sdp_gateway'@'%';
GRANT SELECT ON sdp_biz.md_dim_band_scheme TO 'sdp_gateway'@'%';
GRANT SELECT ON sdp_biz.md_dim_band TO 'sdp_gateway'@'%';
GRANT SELECT ON sdp_biz.md_dim_band_member TO 'sdp_gateway'@'%';
GRANT SELECT ON sdp_biz.md_dim_std_value TO 'sdp_gateway'@'%';
GRANT SELECT (alias_id, alias_text, enterprise_id, value_id) ON sdp_biz.md_dim_std_alias TO 'sdp_gateway'@'%';
GRANT SELECT ON sdp_biz.md_dim_dn_map TO 'sdp_gateway'@'%';
GRANT SELECT ON sdp_biz.md_dim_merge_group TO 'sdp_gateway'@'%';
GRANT SELECT ON sdp_biz.md_dim_theory_weight TO 'sdp_gateway'@'%';
GRANT SELECT ON sdp_biz.md_material_grade TO 'sdp_gateway'@'%';
GRANT SELECT ON sdp_biz.md_material_alias TO 'sdp_gateway'@'%';
GRANT SELECT ON sdp_biz.md_mill TO 'sdp_gateway'@'%';
GRANT SELECT (brand_id, mill_id, name, standard_value, status) ON sdp_biz.md_brand TO 'sdp_gateway'@'%';
GRANT SELECT ON sdp_biz.md_brand_category TO 'sdp_gateway'@'%';
GRANT SELECT ON sdp_biz.md_brand_alias TO 'sdp_gateway'@'%';
GRANT SELECT ON sdp_biz.md_region TO 'sdp_gateway'@'%';

-- 上传条件规则（T-M2-04）：经销企业在下游经销端“上传条件规则”页配置销售、库存各一套规则（草稿、试算、保存成版本、取消待生效、回滚）。
-- 下游业务服务要读写规则版本表 upload_rule_version（迁移 V250）：查询、插入（建草稿）、更新（改草稿、记试算、保存、取消、失效）。
-- 不给删除：版本不删，草稿也不删（“放弃修改”是把草稿的内容换回现在执行的规则）。
-- 开放接入网关只给查询：ERP 调 GET /openapi/v1/rules/effective 拉当前生效规则，上传接口在写消息队列之前按当前生效规则过滤，
--   都只读这张表；网关自己的代码只能用规则的只读入口（架构规则管着）。上游查询服务不给：规则不对上游披露。
-- 到了生效时间把待生效的版本标成生效中的任务在业务后台跑，sdp_biz 账号对业务库已有库级读写权限，不用再授。
GRANT SELECT, INSERT, UPDATE ON sdp_biz.upload_rule_version TO 'sdp_downstream'@'%';
GRANT SELECT ON sdp_biz.upload_rule_version TO 'sdp_gateway'@'%';

-- 价格上传开关与字段丢弃（T-M2-05）：经销企业在下游经销端“上传设置”页的“价格上传”一块开关价格上传、改披露用途、改范围、改口径默认值、提交清除。
-- 下游业务服务要读写三张表：价格上传设置 price_upload_setting（迁移 V260）查询、插入（第一次开启）、更新（改设置）；
--   变更记录 price_upload_change_log（V261）查询、插入，记录只插入不改；
--   清除请求 price_purge_request（V262）查询、插入（登记请求）、更新（把状态往前推）。三张表都不给删除。
-- 开放接入网关只给设置表的查询：上传接口在写消息队列之前按设置丢弃价格字段，上传设置查询接口回答“价格上传开没开、范围、口径默认值”，
--   都只读这张表；网关自己的代码只能用价格上传的只读入口（架构规则管着）。变更记录、清除请求网关用不到，不给。
-- 上游查询服务不给：价格上传设置不对上游披露。
-- 清除请求的执行在数据处理服务那一头（T-M2-06、T-M2-11），到时候它要什么授权由那边的任务加。
GRANT SELECT, INSERT, UPDATE ON sdp_biz.price_upload_setting TO 'sdp_downstream'@'%';
GRANT SELECT, INSERT ON sdp_biz.price_upload_change_log TO 'sdp_downstream'@'%';
GRANT SELECT, INSERT, UPDATE ON sdp_biz.price_purge_request TO 'sdp_downstream'@'%';
GRANT SELECT ON sdp_biz.price_upload_setting TO 'sdp_gateway'@'%';
