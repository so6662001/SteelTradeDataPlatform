package com.sdp.masterdata.dict;

import java.util.List;

/**
 * 查字典的结果，结构照原型“接口文档”页 {@code GET /dicts/{type}} 的响应示例。
 *
 * @param type    字典类型的编码，例如 category、dimension-templates
 * @param version 现行的版本号
 * @param changed 和调用方带来的 sinceVersion 比，变了没有；没带 sinceVersion 时为 true
 * @param items   条目，类型见 {@link DictItems}；没有变化时是空列表
 */
public record DictResult(String type, String version, boolean changed, List<?> items) {
}
