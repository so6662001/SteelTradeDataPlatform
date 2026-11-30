package com.sdp.masterdata.change;

import java.time.LocalDateTime;

/**
 * 一种字典的一个版本。
 *
 * @param type      哪种字典
 * @param seq       版本序号，从 1 起只增不减；比较新旧用它
 * @param label     给 ERP 看的版本号：年.月.当月第几版，例如 2026.11.02
 * @param changeRef 这一版是哪张变更单带来的；初始版本为 null
 * @param changedAt 这一版从什么时候开始
 */
public record DictVersion(DictType type, long seq, String label, String changeRef, LocalDateTime changedAt) {
}
