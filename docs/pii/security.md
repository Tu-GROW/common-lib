# PII Encryption: security

[PII overview](README.md) · [Back to the main README](../../README.md)

## The short answer

The algorithm and code are not the secret: assume anyone can read them. What matters is who holds the keys and who is allowed to cause a decrypt. Obfuscating the code or writing the core in another language does not change that: anyone who can run code in a process that holds keys, or that can call the decrypt path, can get plaintext.

## What the library does

These are speed bumps and audit points inside the process:

- Decrypt and lookup are denied unless a purpose scope is active, the purpose is on a reviewed allowlist, and it is under its per-minute limit.
- Blind-index lookups are guarded too: a lookup is an equality oracle that confirms whether a guessed value exists.
- Rotation paths (`reencrypt`, `bidxOfEncrypted`) never return plaintext, and normalizers are a fixed set, so no caller-supplied code sees decrypted values.
- No PII in exceptions or logs. AES-GCM detects tampering. Keys are validated at startup.

## What it cannot do

A developer who can ship code to a pod that holds the keys can build their own `CryptoService`, read the key environment variables or dump the heap. In-process controls stop accidents, lazy bulk queries and casual abuse, and leave a trail. The real boundary has to be outside the application's trust zone.

## Controls that move the boundary

Highest value first:

1. **Key custody.** Prefer Vault Transit or a cloud KMS: the application sends data and gets results back, keys never leave, every operation is in the audit log, and policy and rate limits are per service identity. KV and environment modes keep keys in application memory. A Transit backend needs a crypto-level interface (encrypt, decrypt, hmac) that this library does not include yet; the guard and purposes would still apply on top.
2. **Separate keys and identities.** One key family and one Vault role per service or data class, so compromising one service does not expose the others.
3. **Shrink the decrypt surface.** Few services get plaintext access. Everyone else gets masked or tokenized values, or calls a small internal service with purpose-specific operations (verify, show the last 4, send to a channel). Bulk export is a separate, approved operation.
4. **Change control.** Code owners on the library, and on the allowed-purposes list, the rate limits and `pii.guard.enabled`. CI fails any production config with the guard disabled or a purpose added without security approval. Signed commits, protected branches, no direct pushes.
5. **Supply chain.** Only CI publishes artifacts, signed and with an SBOM. Consumers pin exact versions (no SNAPSHOT in production) and review upgrade PRs. Admission control runs only signed images.
6. **Runtime.** No human `kubectl exec` or secret reads in production namespaces, tight RBAC, etcd encryption, network policies. Disable actuator heap dumps (they contain keys and plaintext). Never log request or response bodies containing PII.
7. **Detection.** Ship Vault audit and database audit logs off the host. Alert on decrypt-volume anomalies, denied-access spikes, new purposes, bulk reads and key reads by unexpected identities. Plant decoy records (honeytokens) whose access always pages someone. Review access periodically.
8. **Break-glass.** Time-boxed, two-person approval, fully logged. No standing human access to plaintext or keys.
9. **Database.** Application-level encryption already keeps DBAs and backups from reading plaintext. Keep keys out of backups and restrict who can `SELECT` from the pii schema.

## Should the core be in another language?

Possible (Rust, Go or C called through JNI or the Foreign Function and Memory API), but only worth it for two reasons: one implementation shared across many languages, or tighter memory hygiene such as zeroizing buffers. The costs are a per-OS and per-architecture build matrix, native crashes that take down the JVM, harder debugging and a larger supply chain. For many languages, the [wire format](spec.md) and its test vectors let each platform implement the same scheme with its own vetted crypto. It does not change the insider model above.

## Checklist

- [ ] Library repository protected (code owners, required reviews, signed commits)
- [ ] CI-only publishing, signed artifacts, SBOM
- [ ] Production configs checked by CI: guard enabled, purposes reviewed
- [ ] Key custody decided (Transit or KMS versus KV) and per-service keys in place
- [ ] No heap dump or actuator exposure; PII redacted in logs
- [ ] Alerts and honeytokens live
