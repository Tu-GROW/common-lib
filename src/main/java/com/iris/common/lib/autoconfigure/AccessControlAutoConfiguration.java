package com.iris.common.lib.autoconfigure;

import com.iris.common.lib.security.AccessControlAdvisor;
import com.iris.common.lib.security.AccessDeniedExceptionHandler;
import com.iris.common.lib.security.AccessProperties;
import com.iris.common.lib.security.OwnershipResolver;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@EnableConfigurationProperties(AccessProperties.class)
public class AccessControlAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public AccessControlAdvisor accessControlAdvisor(ObjectProvider<OwnershipResolver> resolvers,
                                                     AccessProperties properties) {
        return new AccessControlAdvisor(resolvers, properties);
    }

    @Bean
    @ConditionalOnMissingBean
    public AccessDeniedExceptionHandler accessDeniedExceptionHandler() {
        return new AccessDeniedExceptionHandler();
    }
}
