package com.sdp.ports.config;

import com.sdp.ports.support.LocalStub;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.core.env.Environment;

/**
 * 启动时检查端口的配置，不对就让启动失败。检查三件事：
 * <ol>
 *   <li>{@code sdp.ports.端口名.provider} 的值只能是 stub、huodaizi，个别端口还可以是 none。写错了不猜，直接失败。</li>
 *   <li>配置了某种实现，容器里就必须有这个端口的实现。配置成 huodaizi 而真的适配实现还没有写出来时，启动失败，
 *       <b>不会退回本地替身</b>。</li>
 *   <li>容器里出现了本地替身，对应端口的配置就必须是 stub。这样无论替身是怎么进容器的
 *       （自动配置之外有人手工登记、测试配置被带进正式代码），只要没有明确配置就启动失败。</li>
 * </ol>
 * 第 3 项查两遍：登记完成后按声明的类型查一遍，全部单例创建完成后按实际对象再查一遍
 * （有人把替身声明成接口类型返回时，第一遍看不出来）。
 */
public class PortProviderValidator implements BeanFactoryPostProcessor, SmartInitializingSingleton {

    private static final Logger log = LoggerFactory.getLogger(PortProviderValidator.class);

    private final Environment environment;
    private ConfigurableListableBeanFactory beanFactory;

    public PortProviderValidator(Environment environment) {
        this.environment = environment;
    }

    @Override
    public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory) {
        this.beanFactory = beanFactory;
        for (PortKind kind : PortKind.values()) {
            String raw = PortSelection.rawValue(environment, kind);
            if (raw.isEmpty()) {
                continue;
            }
            PortProvider provider = PortProvider.fromConfigValue(raw).orElse(null);
            if (provider == null || (provider == PortProvider.NONE && !kind.noneAllowed())) {
                throw new PortConfigurationException(
                        kind.providerProperty() + " 的值“" + raw + "”不能用。" + kind.displayName()
                                + "端口可以用的值：" + allowedValues(kind) + "。",
                        "把 " + kind.providerProperty() + " 改成上面的值之一；应用不用这个端口就去掉这一项。");
            }
            if (beanFactory.getBeanNamesForType(kind.portType(), true, false).length == 0) {
                throw new PortConfigurationException(
                        "配置了 " + kind.providerProperty() + "=" + provider.configValue() + "，但容器里没有"
                                + kind.displayName() + "端口（" + kind.portType().getSimpleName() + "）的实现。"
                                + (provider == PortProvider.HUODAIZI ? "货袋子适配实现还没有接入。" : "")
                                + "应用不会退回本地替身。",
                        "开发和测试环境要用本地替身，就明确配置 " + kind.providerProperty() + "=stub；"
                                + "生产环境要等货袋子适配实现接入后再启用这个端口。");
            }
            if (provider == PortProvider.STUB) {
                log.warn("{}端口用的是本地替身（{}=stub）。替身不连货袋子，只能用于开发和测试，不能用于生产环境。",
                        kind.displayName(), kind.providerProperty());
            }
        }
        for (String beanName : beanFactory.getBeanNamesForType(LocalStub.class, true, false)) {
            requireStubSelected(beanName, beanFactory.getType(beanName, false));
        }
    }

    @Override
    public void afterSingletonsInstantiated() {
        if (beanFactory == null) {
            return;
        }
        beanFactory.getBeansOfType(LocalStub.class, false, false)
                .forEach((beanName, stub) -> requireStubSelected(beanName, stub.getClass()));
    }

    private void requireStubSelected(String beanName, Class<?> beanType) {
        if (beanType == null) {
            return;
        }
        for (PortKind kind : PortKind.values()) {
            if (!kind.portType().isAssignableFrom(beanType)) {
                continue;
            }
            Optional<PortProvider> selected = PortSelection.selected(environment, kind);
            if (selected.isEmpty() || selected.get() != PortProvider.STUB) {
                throw new PortConfigurationException(
                        "容器里登记了" + kind.displayName() + "端口的本地替身（Bean 名 " + beanName + "），但 "
                                + kind.providerProperty() + " 没有配置成 stub。本地替身不允许在没有明确配置的情况下生效。",
                        "确实要用替身（只限开发和测试环境），就明确配置 " + kind.providerProperty() + "=stub；"
                                + "否则去掉登记这个替身的代码。");
            }
        }
    }

    private static String allowedValues(PortKind kind) {
        return kind.noneAllowed() ? "stub、huodaizi、none" : "stub、huodaizi";
    }
}
