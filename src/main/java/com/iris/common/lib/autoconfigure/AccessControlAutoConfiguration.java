package com.iris.common.lib.autoconfigure;

import com.iris.common.lib.security.AccessControlAspect;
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
    public AccessControlAspect accessControlAspect(ObjectProvider<OwnershipResolver> resolvers,
                                                   AccessProperties properties) {
        return new AccessControlAspect(resolvers, properties);
    }
}
