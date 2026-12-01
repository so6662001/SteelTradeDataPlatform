/**
 * 消息队列（RocketMQ）的最小收发（T-M2-02 加的）：发一条消息、按消费组取一批、处理完提交位置。
 *
 * <p>业务代码只认 {@link com.sdp.common.mq.MqProducer}、{@link com.sdp.common.mq.MqConsumer} 两个接口。
 * 现在的实现 {@link com.sdp.common.mq.RemotingMqClient} 是用 JDK 的套接字按 RocketMQ 的 remoting 协议写的：
 * 本机的 Maven 仓库里没有 RocketMQ 的官方客户端，构建又规定离线，装不了。它只做了这里用到的几件事
 * （取路由、发送、给队列加锁、拉取、提交消费位置），没有事务消息、延时消息、消息轨迹。以后换成官方客户端只换这个实现类。
 *
 * <p>这个包不碰数据库，哪个模块都能引用。
 */
package com.sdp.common.mq;
