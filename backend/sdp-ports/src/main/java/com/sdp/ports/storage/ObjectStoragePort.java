package com.sdp.ports.storage;

import com.sdp.ports.PortErrorCode;
import java.io.InputStream;
import java.time.Duration;
import java.util.Optional;

/**
 * 对象存储端口：导出文件、合同、凭证放在货袋子的对象存储里（INT-09）。
 *
 * <p>用途：导出服务“保存文件，设过期时间”、下载时给“限时下载地址”（SQ-07、UP-42）；合同下载（UP-60）；
 * 转账凭证（BL-02）；资格和申报的证明材料。原始报文归档不走这个端口，那是数据处理服务自己的存储。
 *
 * <p>端口只管存取，不管谁能看：导出文件“任务未过期、资格有效、大类仍在可见范围内”才能下载（SQ-07），
 * 凭证、合同只有当事企业和平台财务能看，这些都由业务模块在调用端口之前判断。
 *
 * <p>规则：
 * <ul>
 *   <li>文件写入后不可修改。同一个键、同样的内容再写一次，返回原来的结果（幂等）；同一个键、内容不同，
 *       报 {@link PortErrorCode#OBJECT_ALREADY_EXISTS}。要换内容就用新的键。</li>
 *   <li>可以设过期时间。过期后不能读、不能生成下载地址，报 {@link PortErrorCode#OBJECT_EXPIRED}。</li>
 *   <li>下载地址是限时的，有效期最长 {@link #MAX_LINK_VALIDITY}，并且不超过文件自己的过期时间。</li>
 *   <li>删除是幂等的，删不存在的文件不报错。</li>
 *   <li>键用 / 分段，每段只能是字母、数字、点、下划线、连字符，不能以点开头。键里不要放企业名称、手机号。</li>
 * </ul>
 */
public interface ObjectStoragePort {

    /** 限时下载地址的最长有效期。 */
    Duration MAX_LINK_VALIDITY = Duration.ofHours(24);

    /**
     * 保存一个文件。端口读完 content 但不关闭它，由调用方关闭。
     */
    StoredObject put(PutObjectCommand command, InputStream content);

    /**
     * 查文件的元信息。已过期但还没有删除的文件也会查到，用 {@link StoredObject#expiredAt} 判断。
     *
     * @return 文件不存在时为空
     */
    Optional<StoredObject> find(String objectKey);

    /**
     * 读文件内容。调用方负责关闭返回的流。
     *
     * @throws com.sdp.common.error.BizException 不存在报 {@link PortErrorCode#OBJECT_NOT_FOUND}，
     *                                           已过期报 {@link PortErrorCode#OBJECT_EXPIRED}
     */
    InputStream open(String objectKey);

    /**
     * 生成限时下载地址。
     *
     * @param validFor 有效期，大于零，不超过 {@link #MAX_LINK_VALIDITY}
     */
    DownloadLink createDownloadLink(String objectKey, Duration validFor);

    /** 删除文件。幂等。 */
    void delete(String objectKey);
}
