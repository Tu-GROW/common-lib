package com.iris.common.lib.pii.providers;

import com.iris.common.lib.pii.crypto.CachingKeyProvider;
import lombok.extern.slf4j.Slf4j;
import org.springframework.vault.core.VaultKeyValueOperations;
import org.springframework.vault.core.VaultKeyValueOperationsSupport.KeyValueBackend;
import org.springframework.vault.core.VaultOperations;
import org.springframework.vault.support.VaultResponse;

/**
 * Reads keys from a Vault KV v2 secret, e.g. secret/pii/keys with fields enc_v1, bidx_v1, enc_v2, ...
 * (base64, 32 bytes each). Keys are fetched once per version and held in memory: same exposure model as
 * env keys, but sourced from Vault with audit, policy and Kubernetes auth. For keys that never reach the
 * app at all, use Vault Transit (a different, crypto-level interface; see SECURITY.md).
 */
@Slf4j
public class VaultKvKeyProvider extends CachingKeyProvider {

    private final VaultKeyValueOperations kv;
    private final String path;

    public VaultKvKeyProvider(VaultOperations vault, String backend, String path, int encCurrent, int bidxCurrent) {
        super(encCurrent, bidxCurrent);
        this.kv = vault.opsForKeyValue(backend, KeyValueBackend.KV_2);
        this.path = path;
    }

    @Override
    protected String fetch(String keyName) {
        VaultResponse res = kv.get(path);
        if (res == null || res.getData() == null) {
            log.error("No Vault secret at {}", path);
            throw new IllegalStateException("No Vault secret at " + path);
        }
        Object v = res.getData().get(keyName);
        if (v == null) {
            log.warn("Vault secret {} has no field {}", path, keyName);
            return null;
        }
        log.info("Loaded PII key {} from Vault path {}", keyName, path);   // name only, never the value
        return v.toString();
    }
}
