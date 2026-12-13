package com.iris.common.lib.crypto.pii;

import com.iris.common.lib.autoconfigure.PiiCryptoAutoConfiguration;
import com.iris.common.lib.pii.config.*;
import com.iris.common.lib.pii.crypto.BlindIndex;
import com.iris.common.lib.pii.crypto.CryptoService;
import com.iris.common.lib.pii.crypto.KeyProvider;
import com.iris.common.lib.pii.providers.EnvKeyProvider;
import com.iris.common.lib.pii.providers.VaultKvKeyProvider;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.vault.core.VaultKeyValueOperations;
import org.springframework.vault.core.VaultKeyValueOperationsSupport.KeyValueBackend;
import org.springframework.vault.core.VaultOperations;
import org.springframework.vault.support.VaultResponse;

import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PiiCryptoAutoConfigurationTest {

    private static String b64(int seed) { return Base64.getEncoder().encodeToString(FixedKeys.bytes(seed)); }

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(PiiCryptoAutoConfiguration.class))
            .withPropertyValues("PII_ENC_V1=" + b64(1), "PII_BIDX_V1=" + b64(100));

    @Test
    void wiresEverythingFromEnvKeysByDefault() {
        runner.run(ctx -> {
            assertThat(ctx).hasSingleBean(KeyProvider.class);
            assertThat(ctx).hasSingleBean(EnvKeyProvider.class);
            assertThat(ctx).hasSingleBean(CryptoService.class);
            assertThat(ctx).hasSingleBean(BlindIndex.class);
            assertThat(ctx).hasSingleBean(PiiAccessGuard.class);
            assertThat(ctx).hasSingleBean(PiiConverter.class);
            assertThat(ctx).hasSingleBean(PiiPurposeAspect.class);
            assertThat(ctx).doesNotHaveBean(VaultKvKeyProvider.class);
        });
    }

    @Test
    void aMissingKeyFailsStartup() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(PiiCryptoAutoConfiguration.class))
                .withPropertyValues("PII_ENC_V1=" + b64(1))   // no blind-index key
                .run(ctx -> {
                    assertThat(ctx).hasFailed();
                    assertThat(ctx).getFailure().rootCause().hasMessageContaining("bidx_v1");
                });
    }

    @Test
    void theGuardIsOnByDefaultAndDeniesEverythingUntilPurposesAreConfigured() {
        runner.run(ctx -> {
            CryptoService crypto = ctx.getBean(CryptoService.class);
            byte[] blob = crypto.encrypt("x");
            assertThatThrownBy(() -> PiiAccess.run("anything", () -> crypto.decrypt(blob)))
                    .isInstanceOf(PiiAccessDeniedException.class);
        });
    }

    @Test
    void anAllowedPurposeCanDecryptAndOthersCannot() {
        runner.withPropertyValues("pii.guard.allowed-purposes=reports").run(ctx -> {
            CryptoService crypto = ctx.getBean(CryptoService.class);
            byte[] blob = crypto.encrypt("x");
            assertThat(PiiAccess.call("reports", () -> crypto.decrypt(blob))).isEqualTo("x");
            assertThatThrownBy(() -> crypto.decrypt(blob)).isInstanceOf(PiiAccessDeniedException.class);
            assertThatThrownBy(() -> PiiAccess.run("exports", () -> crypto.decrypt(blob)))
                    .isInstanceOf(PiiAccessDeniedException.class);
        });
    }

    @Test
    void perPurposeLimitsAreBoundFromProperties() {
        runner.withPropertyValues("pii.guard.allowed-purposes=p", "pii.guard.max-per-minute.p=2").run(ctx -> {
            CryptoService crypto = ctx.getBean(CryptoService.class);
            byte[] blob = crypto.encrypt("x");
            PiiAccess.run("p", () -> { crypto.decrypt(blob); crypto.decrypt(blob); });
            assertThatThrownBy(() -> PiiAccess.run("p", () -> crypto.decrypt(blob)))
                    .isInstanceOf(PiiAccessDeniedException.class);
        });
    }

    @Test
    void theGuardCanBeDisabledExplicitly() {
        runner.withPropertyValues("pii.guard.enabled=false").run(ctx ->
                assertThat(ctx.getBean(PiiAccessGuard.class)).isSameAs(PiiAccessGuard.ALLOW_ALL));
    }

    @Test
    void keyVersionsAndLookupWindowAreBound() {
        runner.withPropertyValues(
                        "PII_ENC_V2=" + b64(2), "PII_BIDX_V2=" + b64(101),
                        "pii.key.current=2", "pii.bidx.current=2", "pii.bidx.min-version=1",
                        "pii.guard.allowed-purposes=p")
                .run(ctx -> {
                    CryptoService crypto = ctx.getBean(CryptoService.class);
                    assertThat(CryptoService.version(crypto.encrypt("x"))).isEqualTo(2);
                    BlindIndex bidx = ctx.getBean(BlindIndex.class);
                    assertThat(bidx.of("email", "x")[0]).isEqualTo((byte) 2);
                    assertThat(PiiAccess.call("p", () -> bidx.candidates("email", "x"))).hasSize(2);   // v1 and v2
                });
    }

    @Test
    void aCustomKeyProviderIsUsedWhenConfigured() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(PiiCryptoAutoConfiguration.class))
                .withPropertyValues("pii.key-provider=custom")
                .withBean(KeyProvider.class, FixedKeys::new)
                .run(ctx -> {
                    assertThat(ctx).hasNotFailed();
                    assertThat(ctx).hasSingleBean(KeyProvider.class);
                    assertThat(ctx).doesNotHaveBean(EnvKeyProvider.class);
                    assertThat(ctx.getBean(KeyProvider.class)).isInstanceOf(FixedKeys.class);
                    assertThat(ctx.getBean(CryptoService.class).encrypt("x")).isNotEmpty();
                });
    }

    @Test
    void theVaultProviderIsUsedWhenConfigured() {
        VaultOperations vault = mock(VaultOperations.class);
        VaultKeyValueOperations kv = mock(VaultKeyValueOperations.class);
        Map<String, Object> data = new HashMap<>();
        data.put("enc_v1", b64(1));
        data.put("bidx_v1", b64(100));
        VaultResponse response = new VaultResponse();
        response.setData(data);
        when(vault.opsForKeyValue("kv", KeyValueBackend.KV_2)).thenReturn(kv);
        when(kv.get("apps/pii")).thenReturn(response);

        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(PiiCryptoAutoConfiguration.class))
                .withBean(VaultOperations.class, () -> vault)
                .withPropertyValues("pii.key-provider=vault", "pii.vault.backend=kv", "pii.vault.path=apps/pii")
                .run(ctx -> {
                    assertThat(ctx).hasNotFailed();
                    assertThat(ctx).hasSingleBean(VaultKvKeyProvider.class);
                    assertThat(ctx).doesNotHaveBean(EnvKeyProvider.class);
                    assertThat(ctx.getBean(CryptoService.class).encrypt("x")).isNotEmpty();
                });
    }
}
