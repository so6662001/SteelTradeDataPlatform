/**
 * 参数中心与双人复核（T-M0-12）的实现。业务代码用的接口在 sdp-common 的 com.sdp.common.params：
 * 读参数用 {@code ParamReader}，登记一种可复核的变更类型实现 {@code ReviewableChangeType}。
 * 这个模块只被应用引用，别的库模块不直接依赖它。
 */
package com.sdp.params;
