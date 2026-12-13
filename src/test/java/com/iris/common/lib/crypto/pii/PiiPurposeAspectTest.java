package com.iris.common.lib.crypto.pii;

import com.iris.common.lib.autoconfigure.PiiCryptoAutoConfiguration;
import com.iris.common.lib.pii.config.PiiAccess;
import com.iris.common.lib.pii.config.PiiAccessDeniedException;
import com.iris.common.lib.pii.config.PiiPurpose;
import com.iris.common.lib.pii.crypto.CryptoService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.aop.AopAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;


import java.util.Base64;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PiiPurposeAspectTest {

    private static String b64(int seed) { return Base64.getEncoder().encodeToString(FixedKeys.bytes(seed)); }

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(AopAutoConfiguration.class, PiiCryptoAutoConfiguration.class))
            .withUserConfiguration(Beans.class)
            .withPropertyValues("PII_ENC_V1=" + b64(1), "PII_BIDX_V1=" + b64(100),
                    "pii.guard.allowed-purposes=reports,exports");

    @Configuration(proxyBeanMethods = false)
    static class Beans {
        @Bean Reports reports(CryptoService c) { return new Reports(c); }
        @Bean ExportJob exportJob(CryptoService c) { return new ExportJob(c); }
    }

    public static class Reports {
        private final CryptoService crypto;
        public Reports(CryptoService crypto) { this.crypto = crypto; }

        @PiiPurpose("reports")
        public String read(byte[] blob) { return crypto.decrypt(blob); }

        public String readWithoutPurpose(byte[] blob) { return crypto.decrypt(blob); }

        @PiiPurpose("not-allowed")
        public String readWithWrongPurpose(byte[] blob) { return crypto.decrypt(blob); }

        @PiiPurpose("reports")
        public Optional<String> purposeInside() { return PiiAccess.currentPurpose(); }

        @PiiPurpose("reports")
        public void failing() { throw new IllegalStateException("boom"); }
    }

    @PiiPurpose("exports")
    public static class ExportJob {
        private final CryptoService crypto;
        public ExportJob(CryptoService crypto) { this.crypto = crypto; }

        public String run(byte[] blob) { return crypto.decrypt(blob); }

        public Optional<String> purposeInside() { return PiiAccess.currentPurpose(); }

        @PiiPurpose("reports")   // method-level wins over the class-level purpose
        public Optional<String> overriddenPurpose() { return PiiAccess.currentPurpose(); }
    }

    @Test
    void aMethodLevelPurposeAllowsDecryptAndIsGoneAfterwards() {
        runner.run(ctx -> {
            byte[] blob = ctx.getBean(CryptoService.class).encrypt("x");
            assertThat(ctx.getBean(Reports.class).read(blob)).isEqualTo("x");
            assertThat(PiiAccess.currentPurpose()).isEmpty();
        });
    }

    @Test
    void withoutTheAnnotationDecryptIsDenied() {
        runner.run(ctx -> {
            byte[] blob = ctx.getBean(CryptoService.class).encrypt("x");
            assertThatThrownBy(() -> ctx.getBean(Reports.class).readWithoutPurpose(blob))
                    .isInstanceOf(PiiAccessDeniedException.class);
        });
    }

    @Test
    void aPurposeNotOnTheAllowlistIsDeniedAndPropagatesUnwrapped() {
        runner.run(ctx -> {
            byte[] blob = ctx.getBean(CryptoService.class).encrypt("x");
            assertThatThrownBy(() -> ctx.getBean(Reports.class).readWithWrongPurpose(blob))
                    .isInstanceOf(PiiAccessDeniedException.class);
            assertThat(PiiAccess.currentPurpose()).isEmpty();
        });
    }

    @Test
    void aClassLevelAnnotationAppliesToEveryMethod() {
        runner.run(ctx -> {
            byte[] blob = ctx.getBean(CryptoService.class).encrypt("x");
            ExportJob job = ctx.getBean(ExportJob.class);
            assertThat(job.run(blob)).isEqualTo("x");
            assertThat(job.purposeInside()).contains("exports");
        });
    }

    @Test
    void aMethodAnnotationOverridesTheClassAnnotation() {
        runner.run(ctx -> assertThat(ctx.getBean(ExportJob.class).overriddenPurpose()).contains("reports"));
    }

    @Test
    void thePurposeIsActiveInsideTheMethod() {
        runner.run(ctx -> assertThat(ctx.getBean(Reports.class).purposeInside()).contains("reports"));
    }

    @Test
    void theScopeIsRestoredWhenTheMethodThrows() {
        runner.run(ctx -> {
            assertThatThrownBy(() -> ctx.getBean(Reports.class).failing()).isInstanceOf(IllegalStateException.class);
            assertThat(PiiAccess.currentPurpose()).isEmpty();
        });
    }

    @Test
    void anOuterScopeIsRestoredAfterACallThatOpensItsOwn() {
        runner.run(ctx -> {
            try (PiiAccess.Scope outer = PiiAccess.enter("exports")) {
                assertThat(ctx.getBean(Reports.class).purposeInside()).contains("reports");
                assertThat(PiiAccess.currentPurpose()).contains("exports");
            }
        });
    }
}
