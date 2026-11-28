package com.sdp.ports.storage;

/**
 * 文件的种类。INT-09 列的是导出文件、合同、凭证；证明材料是本板块按同样的方式存放的另一类。
 */
public enum StorageCategory {

    /** 导出文件 */
    EXPORT_FILE,
    /** 合同、协议文本 */
    CONTRACT,
    /** 转账凭证 */
    PAYMENT_VOUCHER,
    /** 证明材料与申报附件（厂家资格的自产证明、无库存经营的申报材料等） */
    SUPPORTING_MATERIAL
}
