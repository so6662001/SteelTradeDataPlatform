/**
 * 披露判定内核：给定“单元格 + 企业”的贡献和门槛，判定一个格子能不能披露、给上游看的是什么样子。
 *
 * <p>全部是纯函数，不依赖数据库、不依赖 Spring、不依赖其他模块，门槛由调用方传进来。架构测试会检查。
 * 入口是 {@link com.sdp.disclosure.DisclosureKernel}；用法、判定顺序和 PRD 步骤的对照见
 * {@code backend/README.md} 的“披露判定内核”一节。
 */
package com.sdp.disclosure;
