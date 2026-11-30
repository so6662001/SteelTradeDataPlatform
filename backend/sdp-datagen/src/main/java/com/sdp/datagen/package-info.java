/**
 * 测试数据生成器（T-M0-13）：按 S、M、L 三档规模给测试环境和压测造数据的命令行工具。
 *
 * <p>{@code scale} 是规模模型（docs/dev/performance.md 第 1 节的假设和第 4 节的三档）；{@code core} 是框架
 * （一个域一个生成器、可重现的随机数、断点续造、限速、清理）；{@code domain} 下面每个域一个包；
 * {@code persistence.库名} 是落库的那一半。用法和“怎么加一个生成器”见 backend/README.md 的“测试数据生成器”一节。
 *
 * <p>它不是六个应用之一，不随应用部署，任何应用和库模块都不许依赖它（有架构规则拦着）。
 */
package com.sdp.datagen;
