package com.sdp.access;

/**
 * 应用是谁停用的。企业自己停用的由企业重新启用，平台停用的由平台重新启用〔自行决定〕：
 * 和板块状态“谁暂停的谁恢复”是一个道理，免得一方关掉的上传通道被另一方打开。
 */
public enum AccessDisabledBy {

    ENTERPRISE,
    OPERATOR
}
