package com.sdp.ports.support;

/**
 * 标记：这个类是端口的本地替身，不是真的货袋子实现。
 *
 * <p>替身只在配置里明确写了 {@code sdp.ports.端口名.provider=stub} 时才登记。启动时的检查
 * （{@code PortProviderValidator}）发现容器里有带这个标记的组件、而对应的配置没有选替身，就让启动失败，
 * 防止替身在生产环境悄悄生效。业务代码不引用替身类，只引用端口接口；测试代码可以引用替身来设置它的行为。
 */
public interface LocalStub {

    /** 可以让替身的下一次或下几次调用按指定的错误失败，用来模拟货袋子不可用、超时。 */
    StubFaults faults();
}
