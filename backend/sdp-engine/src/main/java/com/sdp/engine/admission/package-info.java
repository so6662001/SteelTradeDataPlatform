/**
 * 查询准入（T-M4-06）：PRD 08 第 1.1 节判定顺序里的第 2 步（查询形态）、第 4 步（可见范围）、第 5 步（品类有效池）。
 *
 * <p>所有出数的路径（看板、多维查询、量价视图、导出、查询方案、定时发送、拉取接口）在读事实数据以前，
 * 都先调 {@link com.sdp.engine.admission.QueryAdmission#admit}，拿到 {@link com.sdp.engine.admission.AdmittedQuery}
 * 再往下做；这个结果只有准入组件造得出来。出口不同不改变任何一条规则。
 *
 * <p>这里不读事实数据，不做第 6 步以后的判定，也不提供 HTTP 接口。各条规则在 rule 包里，一条一个类。
 */
package com.sdp.engine.admission;
