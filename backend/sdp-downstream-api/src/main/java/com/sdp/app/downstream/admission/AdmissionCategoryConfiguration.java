package com.sdp.app.downstream.admission;

import com.sdp.enterprise.admission.AcceptedCategoryLookup;
import com.sdp.masterdata.category.CategoryDirectory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 准入的受理范围从哪里来：配置项 {@code sdp.enterprise.admission.category-source}。
 * <ul>
 *   <li>{@code masterdata}（默认）：问品类树；</li>
 *   <li>{@code prototype}：不登记这个 Bean，企业模块退回它自带的那份照原型抄的固定清单（里面有“不在受理范围内”的示例大类，
 *       品类树里现在没有这样的大类），只给测试和演示用。</li>
 * </ul>
 */
@Configuration(proxyBeanMethods = false)
class AdmissionCategoryConfiguration {

    static final String SOURCE_PROPERTY = "sdp.enterprise.admission.category-source";

    @Bean
    @ConditionalOnProperty(name = SOURCE_PROPERTY, havingValue = "masterdata", matchIfMissing = true)
    AcceptedCategoryLookup admissionAcceptedCategoryLookup(ObjectProvider<CategoryDirectory> directory) {
        return new CategoryDirectoryAcceptedLookup(directory);
    }
}
