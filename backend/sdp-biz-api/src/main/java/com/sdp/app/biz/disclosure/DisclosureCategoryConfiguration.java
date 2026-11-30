package com.sdp.app.biz.disclosure;

import com.sdp.masterdata.category.CategoryDirectory;
import com.sdp.params.disclosure.DisclosureCategoryLookup;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 披露粒度的大类从品类树来：把参数中心的小接口接到主数据的 {@link CategoryDirectory}。 */
@Configuration(proxyBeanMethods = false)
class DisclosureCategoryConfiguration {

    @Bean
    DisclosureCategoryLookup disclosureCategoryLookup(ObjectProvider<CategoryDirectory> directory) {
        return new CategoryDirectoryDisclosureLookup(directory);
    }
}
