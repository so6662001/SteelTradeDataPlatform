package com.sdp.engine.admission;

/**
 * 查询形态被拒绝的原因。每条规则有自己的原因，测试和排查按它区分；给调用方的错误码都是“参数不合法”（2003），不新增错误码。
 *
 * <p>提示是固定的文字：不带企业名称、数量，也不带任何被屏蔽的内容。
 */
public enum QueryRejectReason {

    // 请求本身不完整、写法不对
    TIME_RANGE_INVALID("时间范围不完整，或者起点晚于终点"),
    TIME_GRAIN_INVALID("按时间展开时要选一个时间粒度：日、周、旬、月、季、年"),
    DIMENSION_DUPLICATED("同一个维度只能在行、列里出现一次，筛选条件也只能设一组"),
    DIMENSION_NOT_FILTERABLE("这个维度不能设筛选条件"),
    FILTER_MEMBERS_INVALID("筛选条件要至少选中一项，选中的项不能为空"),

    // PRD 08 第 1.4 节
    ENTERPRISE_DIMENSION("不提供按企业查看、筛选或排除"),
    EXCLUDE_FILTER("筛选不支持“排除某项”，只支持层级选择和多选包含"),
    FILTER_MODE_UNSUPPORTED("筛选只支持层级选择和多选包含"),
    DRIVE_ATTRIBUTE_DIMENSION("不提供按协议户、达标、接入状态、邀请批次、协议年度、无库存经营查看或筛选"),
    UPLOAD_GRANULARITY_DIMENSION("不提供按上传粒度查看或筛选"),
    UNKNOWN_DIMENSION("不支持这个维度"),
    BRAND_MEMBER_INVALID("品牌只能选“本厂”或“其他品牌”"),

    // 品名以下的层级
    SUB_PRODUCT_NEEDS_SINGLE_PRODUCT("看材质、规格等品名以下的层级，要先选定一个品名"),
    SPEC_LEVEL_NOT_OPEN("该品类暂不提供此粒度"),
    SPEC_LEVEL_BEYOND_DEPTH("该品名暂不提供此粒度"),
    DIMENSION_NOT_IN_TEMPLATE("这个品名没有这个维度"),

    // 需求 21.21（PRD 08 第 1.7 节）：两条分开，省、市是临时限制，销售大区是定稿
    SUB_PRODUCT_WITH_PROVINCE_CITY("材质、规格等品名以下的数据暂时只提供全国的，不能和省、市一起看；可以改为全国，或者保留地区只看到品名"),
    SUB_PRODUCT_WITH_SALES_REGION("销售大区只提供到品名，材质、规格等品名以下的数据不按销售大区提供"),

    // 暂定：品名一级的联立已证实（OQ-303、OQ-347），业务方定了怎么补以后替换
    PRODUCT_WITH_REGION_PROVISIONAL("按品名分省、市、销售大区的数据暂不提供；可以改为全国看品名，或者按大类看地区"),

    // 暂定：平台加的临时限制（OQ-412，需求 N-103 待确认）。分地区的表的联立检查通过以前，地区只接受全国
    SUB_NATIONAL_REGION_PROVISIONAL("分省、分市、销售大区的数暂不提供"),

    // PV-133
    WHOLE_PERIOD_REQUIRED("看品名以下的层级，时间范围的起止要选整周期：起点是周期的第一天，终点是周期的最后一天"),
    WHOLE_PERIOD_TIME_GRAIN("看品名以下的层级，按时间展开只能用不比整周期细的旬、月、季、年，不提供日和周"),
    PERIOD_NOT_FINISHED("当期还没有结束的周期不能选，时间范围最晚到上一个已经结束的整周期"),

    // PV-61
    REGION_GRAIN_NOT_OPEN("该品类暂不提供此粒度"),
    TIME_GRAIN_NOT_OPEN("该品类暂不提供此粒度"),
    TIME_RANGE_NOT_OPEN("该品类暂不提供此粒度：时间范围的起止要落在该品类开放的最细时间粒度的整周期上，并且周期已经结束"),

    // 大类和品名的条件对不上
    PRODUCT_OUTSIDE_SELECTED_CATEGORY("所选的品名不在所选的大类里");

    private final String message;

    QueryRejectReason(String message) {
        this.message = message;
    }

    public String message() {
        return message;
    }
}
