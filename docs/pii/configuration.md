# PII Encryption: configuration

[PII overview](README.md) · [Back to the main README](../../README.md)

## Properties

| Property | Default | Description |
|---|---|---|
| `pii.key-provider` | `env` | Where keys come from: `env`, `vault`, or `custom` (you provide a `KeyProvider` bean) |
| `pii.key.current` | `1` | Encryption key version used for new writes |
| `pii.bidx.current` | `1` | Blind-index key version used for new writes. Rotates independently of the encryption key |
| `pii.bidx.min-version` | `1` | Oldest blind-index version still tried on lookups |
| `pii.vault.backend` | `secret` | Vault KV v2 mount (`vault` provider) |
| `pii.vault.path` | `pii/keys` | Secret path holding `enc_v1`, `bidx_v1`, ... (`vault` provider) |
| `pii.guard.enabled` | `true` | The purpose guard. Disabling it logs a warning at startup: forbid it in production configs |
| `pii.guard.allowed-purposes` | empty | Purposes allowed to decrypt and look up. Empty means everything is denied |
| `pii.guard.default-max-per-minute` | `1000` | Per-purpose limit per minute, per JVM |
| `pii.guard.max-per-minute.<purpose>` | none | Override the limit for one purpose |

```yaml
pii:
  key-provider: env
  key.current: 1
  bidx: { current: 1, min-version: 1 }
  guard:
    enabled: true
    allowed-purposes: [customer-create, customer-lookup]
    default-max-per-minute: 1000
    max-per-minute: { customer-lookup: 300 }
```

Keys are two per version, 32 random bytes each, base64:

```bash
openssl rand -base64 32
```

## Key sources

### Environment (`env`, default)

Set `PII_ENC_V<n>` and `PII_BIDX_V<n>` as environment variables (or Spring properties). Load them from your secret store (Kubernetes Secret, sealed secret, SOPS). Do not put them in `application.yaml` or git.

### Vault KV v2 (`vault`)

Keys live in one KV v2 secret with fields `enc_v1`, `bidx_v1`, `enc_v2`, ... Each value is base64 of 32 bytes. The library reads each key once and keeps it in memory.

1. The service needs a `VaultOperations` bean. Easiest: add `spring-cloud-starter-vault-config` and set `spring.config.import: vault://` (check the exact property names against your Spring Cloud Vault version). If you do not use Spring Cloud Vault, define a `VaultTemplate` bean yourself. Without one, startup fails with a message saying so.

```yaml
pii:
  key-provider: vault
  vault: { backend: secret, path: pii/keys }

spring:
  config.import: vault://
  cloud.vault:
    uri: https://vault.internal:8200
    authentication: KUBERNETES
    kubernetes: { role: pii-app }
    kv.enabled: false          # keys are read explicitly by the library
```

2. Load the keys. Use `kv patch` to add a version, never `kv put`: `put` replaces the whole secret and wipes older versions.

```bash
vault kv put   secret/pii/keys enc_v1="$(openssl rand -base64 32)" bidx_v1="$(openssl rand -base64 32)"
vault kv patch secret/pii/keys enc_v2="$(openssl rand -base64 32)"
```

3. Give the service read-only access (KV v2 paths contain `/data/`):

```hcl
path "secret/data/pii/keys" { capabilities = ["read"] }
```

```bash
vault policy write pii-app pii-app.hcl
vault write auth/kubernetes/role/pii-app \
  bound_service_account_names=<sa> bound_service_account_namespaces=<ns> \
  policies=pii-app ttl=15m
```

Moving from environment keys to Vault: load the **same** key values into Vault first, then change `pii.key-provider`. Different values mean existing rows will not decrypt.

Keys in KV (or in env vars) sit in the service's memory. If you need keys that never reach the application, see [Security](security.md).

### Your own (`custom`)

See "Your own key source" in [Usage](usage.md).

## Startup checks

The service fails to start if a current key is missing, blank, not valid base64 or not 32 bytes. Errors name the key (`Missing PII key: bidx_v1`) and never print its value. At startup it logs the provider, the versions in use and the guard settings, and warns if the guard is disabled or the purpose list is empty.
