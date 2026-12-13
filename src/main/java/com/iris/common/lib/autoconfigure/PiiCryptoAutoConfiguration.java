package com.iris.common.lib.autoconfigure;

import com.iris.common.lib.pii.config.PiiAccessGuard;
import com.iris.common.lib.pii.config.PiiConverter;
import com.iris.common.lib.config.PiiCryptoProperties;
import com.iris.common.lib.pii.config.PiiPurposeAspect;
import com.iris.common.lib.pii.config.PurposeGuard;
import com.iris.common.lib.pii.crypto.*;
import com.iris.common.lib.pii.providers.EnvKeyProvider;
import com.iris.common.lib.pii.providers.VaultKvKeyProvider;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.vault.core.VaultOperations;


import java.util.HashSet;
import java.util.Locale;

@Slf4j
@AutoConfiguration
@EnableConfigurationProperties(PiiCryptoProperties.class)
public class PiiCryptoAutoConfiguration {

    // ---- keys: env (default) | vault | custom (your own KeyProvider bean)

    @Bean(initMethod = "verify")
    @ConditionalOnProperty(prefix = "pii", name = "key-provider", havingValue = "env", matchIfMissing = true)
    EnvKeyProvider piiEnvKeyProvider(Environment env, PiiCryptoProperties p) {
        log.info("PII keys: provider=env, enc v{}, bidx v{} (lookups from v{})",
                p.getKey().getCurrent(), p.getBidx().getCurrent(), p.getBidx().getMinVersion());
        return new EnvKeyProvider(n -> env.getProperty("PII_" + n.toUpperCase(Locale.ROOT)),
                p.getKey().getCurrent(), p.getBidx().getCurrent());
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = "com.iris.common.lib.pii.providers.VaultKvKeyProvider")
    @ConditionalOnProperty(prefix = "pii", name = "key-provider", havingValue = "vault")
    static class VaultKeys {
        @Bean(initMethod = "verify")
        VaultKvKeyProvider piiVaultKeyProvider(ObjectProvider<VaultOperations> vaultProvider, PiiCryptoProperties p) {
            VaultOperations vault = vaultProvider.getIfAvailable();
            if (vault == null) {
                throw new IllegalStateException("pii.key-provider=vault but there is no VaultOperations bean. "
                        + "Add spring-cloud-starter-vault-config and set spring.config.import=vault:// "
                        + "(or define a VaultTemplate bean yourself).");
            }

            log.info("PII keys: provider=vault ({}/{}), enc v{}, bidx v{} (lookups from v{})",
                    p.getVault().getBackend(), p.getVault().getPath(),
                    p.getKey().getCurrent(), p.getBidx().getCurrent(), p.getBidx().getMinVersion());
            return new VaultKvKeyProvider(vault, p.getVault().getBackend(), p.getVault().getPath(),
                    p.getKey().getCurrent(), p.getBidx().getCurrent());
        }
    }

    // ---- core beans (deliberately no @ConditionalOnMissingBean on the guard: a second guard bean fails startup)

    @Bean
    PiiAccessGuard piiAccessGuard(PiiCryptoProperties p) {
        PiiCryptoProperties.Guard g = p.getGuard();
        if (!g.isEnabled()) {
            log.warn("PII ACCESS GUARD IS DISABLED: decrypt/lookup are unrestricted");
            return PiiAccessGuard.ALLOW_ALL;
        }
        if (g.getAllowedPurposes().isEmpty()) {
            log.warn("PII guard is enabled but pii.guard.allowed-purposes is empty: every decrypt/lookup will be denied");
        }
        log.info("PII access guard enabled: purposes={}, default={}/min, overrides={}",
                g.getAllowedPurposes(), g.getDefaultMaxPerMinute(), g.getMaxPerMinute());
        return new PurposeGuard(new HashSet<>(g.getAllowedPurposes()), g.getDefaultMaxPerMinute(), g.getMaxPerMinute());
    }

    @Bean
    CryptoService piiCryptoService(KeyProvider keys, PiiAccessGuard guard) {
        return new CryptoService(keys, guard);
    }

    @Bean
    BlindIndex piiBlindIndex(KeyProvider keys, PiiCryptoProperties p, PiiAccessGuard guard) {
        return new BlindIndex(keys, p.getBidx().getMinVersion(), guard);
    }

    // ---- optional integrations
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = "jakarta.persistence.AttributeConverter")
    static class Jpa {
        @Bean
        PiiConverter piiConverter(CryptoService crypto) {
            return new PiiConverter(crypto);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = "org.aspectj.lang.ProceedingJoinPoint")
    static class Aop {
        @Bean
        PiiPurposeAspect piiPurposeAspect() {
            return new PiiPurposeAspect();
        }
    }
}
