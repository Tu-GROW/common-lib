# PII Encryption: testing and troubleshooting

[PII overview](README.md) · [Back to the main README](../../README.md)

## Testing your service

Use fixed test keys and keep the guard **on**, so your tests catch a missing purpose before production does:

```java
@SpringBootTest(properties = {
    // TEST KEYS ONLY (the reference keys from the wire format page). Never use these anywhere real.
    "PII_ENC_V1=AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8=",
    "PII_BIDX_V1=ICEiIyQlJicoKSorLC0uLzAxMjM0NTY3ODk6Ozw9Pj8=",
    "pii.guard.allowed-purposes=customer-create,customer-lookup"
})
class CustomerServiceTest { ... }
```

Unit tests without Spring can build the objects directly. `PiiAccessGuard.ALLOW_ALL` is for tests only:

```java
KeyProvider keys = new EnvKeyProvider(name -> testKeys.get(name), 1, 1);
CryptoService crypto = new CryptoService(keys, PiiAccessGuard.ALLOW_ALL);
```

Things worth a test in your own service:

- Every method that reads or searches PII declares a purpose (a missing one fails with "no purpose scope active").
- A lookup after a key rotation still finds old rows (seed a row under v1, bump the current version, look it up).
- Invalid phone numbers return a 400 and do not echo the input.
- Entities have no `toString()` that prints PII.

## Errors

| Error | Cause | Fix |
|---|---|---|
| `PII decrypt denied: no purpose scope active` | An entity was loaded or `decrypt` was called outside a purpose | Add `@PiiPurpose` to the entry point, or wrap with `PiiAccess.call` / `run` |
| `... purpose not allowed` | The purpose is not on `pii.guard.allowed-purposes` | Add it through a reviewed config change |
| `... rate limit exceeded (N/min)` | The purpose is over its per-JVM limit | Fix the caller (bulk query?) or raise that purpose's limit through review |
| `Missing PII key: enc_v1` | Key not configured | Set `PII_ENC_V1` (or the Vault field) |
| `PII key ... must be 32 bytes` | Key is not 32 bytes of base64 | Regenerate with `openssl rand -base64 32` |
| `decrypt failed` | Wrong key, a key version that is not configured, or tampered data | Check the stored value's version byte against the configured keys |
| `pii.key-provider=vault but there is no VaultOperations bean` | No Vault client in the application | See [Configuration](configuration.md#vault-kv-v2-vault) |
| `invalid phone number` | Input is not a possible number for the region | Return a 400; check the region |
| Purpose denied despite `@PiiPurpose` | Self-invocation, no AOP starter, or a different thread | Annotate the method callers invoke, add `spring-boot-starter-aop`, enter the scope inside the task |

## Logging

The library logs through SLF4J. A logger's name is the class's fully qualified name. It never logs plaintext, ciphertext, blind-index bytes, key material or lookup values: only key names and versions, purposes, field names, counts and exception class names.

| Class | Level | What |
|---|---|---|
| `CachingKeyProvider` | INFO / DEBUG | keys verified at startup (versions) / each key loaded (name) |
| `PiiCryptoAutoConfiguration` | INFO / WARN | provider, versions and guard settings at startup; guard disabled or empty purpose list |
| `VaultKvKeyProvider` | INFO / WARN / ERROR | key loaded from the path; missing field; missing secret |
| `PurposeGuard` | WARN | every denial (no purpose, not allowed, rate limit), and a warning at 80% of a purpose's limit |
| `PiiPurposeAspect` | DEBUG / WARN | purpose opened for a method / a denial with the method that hit it |
| `CryptoService` | WARN / ERROR | decrypt failed (key version and cause: a bad tag means tampered data or the wrong key); encrypt failed |
| `BlindIndex` | DEBUG | lookup field and number of candidate versions |

Alert on `PurposeGuard` warnings, repeated `decrypt failed`, and "PII ACCESS GUARD IS DISABLED". Keep the PII packages at INFO in production and `org.hibernate.orm.jdbc.bind` off: it logs bind parameters.
