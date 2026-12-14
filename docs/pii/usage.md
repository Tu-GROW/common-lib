# PII Encryption: usage

[PII overview](README.md) · [Back to the main README](../../README.md)

## Encrypted fields

Put the converter on any `String` field. Nulls pass through unchanged.

```java
@Convert(converter = PiiConverter.class)
@Column(name = "email", nullable = false)
private String email;
```

- The column must be `BYTEA`. A 25 character email is stored as 54 bytes.
- Encryption happens on every write and uses a fresh random nonce, so the same value never produces the same ciphertext. That is why you cannot search the column directly: use a blind index.
- Loading the entity decrypts the field, so reads need a [purpose](#purposes).
- Spring Data's `save()` treats an entity with a non-null id as existing and runs a `SELECT` first. For new rows with ids assigned by `UuidGenerator.generateV7()`, use `entityManager.persist(...)` or implement `Persistable` to avoid the extra query.

## Searching: blind indexes

For every field you need to look up, store a second column with `BlindIndex.of(field, normalizedValue)`:

```java
c.setEmail(email);
c.setEmailBidx(bidx.of("email", BlindIndex.email(email)));
c.setPhone(phone);
c.setPhoneBidx(bidx.of("phone", BlindIndex.phone(region, phone)));
```

And look up with `candidates(...)`, which tries every key version still in use:

```java
repo.findFirstByEmailBidxIn(bidx.candidates("email", BlindIndex.email(input)));
```

Rules:

- **Normalize the same way on write and lookup**, with the same helper. `"  Alice@Example.COM"` and `"alice@example.com"` must produce the same index.
- **Always look up with `candidates(...)`**, never `of(...)`. During a key rotation, rows exist under more than one key version.
- **Equality only.** A blind index cannot do `LIKE`, ranges or prefix search.
- **The field name is part of the index.** Use the same name string on write and lookup (`"email"`).
- **Uniqueness:** a unique index on the bidx column works inside one key version but cannot see duplicates across versions during a rotation. Check with `candidates(...)` before inserting if uniqueness matters.
- **Lookups are guarded** like decrypts, because a lookup confirms whether a guessed value exists.

## Normalizers

| Normalizer | Helper | Effect |
|---|---|---|
| `Normalizer.EMAIL` | `BlindIndex.email(s)` | trim + lower case |
| `Normalizer.NATIONAL_ID` | `BlindIndex.nationalId(s)` | trim |
| `Normalizer.phone(region)` | `BlindIndex.phone(region, s)` | E.164 for any country (below) |
| `Normalizer.phoneStrict(region)` | none | like `phone`, and the number must also be valid for its country's numbering plan |

Phone numbers need `libphonenumber` in your service. `region` is an ISO 3166-1 alpha-2 code such as `KE`, and it only matters for numbers entered **without** a leading `+country`:

```java
BlindIndex.phone("KE", "0712 345 678")     // +254712345678
BlindIndex.phone("UG", "0712 345 678")     // +256712345678   same digits, different country
BlindIndex.phone("KE", "+44 20 7946 0958") // +442079460958   a + always wins over the region
BlindIndex.phone("US", "(415) 555-2671")   // +14155552671
```

- Pass the customer's (or the market's) region, or require `+` numbers at your API boundary. "0712 345 678" is a different number in Kenya and Uganda.
- Invalid input throws `IllegalArgumentException` and never echoes the value: return a 400 to the client.
- Extensions are dropped (`ext. 12`).
- The set of normalizers is fixed inside the library on purpose, so rotation code can name one without ever seeing plaintext. Need another (for example a normalized postal address)? It is added to the library, not to application code.

## Purposes

Decrypting and looking up are denied unless a purpose scope is active, the purpose is on `pii.guard.allowed-purposes`, and it is under its per-minute limit. The purposes you allow are, in effect, a reviewed list of what your service does with personal data.

```java
@PiiPurpose("customer-lookup")
public Optional<Customer> findByEmail(String email) { ... }
```

- On a **method**, or on a **class** (every public method). A method annotation wins over the class annotation.
- A purpose applies to everything in the call, including entity loads and nested calls.
- **Self-invocation bypasses the proxy.** If `a()` calls `b()` in the same class, only `a()`'s annotation counts: annotate the method callers actually invoke.
- **Scopes are thread-bound.** Enter one inside async tasks, `@Async` methods, scheduled jobs and reactive chains:

```java
executor.submit(() -> PiiAccess.run("customer-lookup", () -> service.doWork()));
```

- Without the AOP starter, or in plain code: `PiiAccess.call("purpose", () -> ...)` or `PiiAccess.run("purpose", () -> ...)`.
- **Adding a purpose** is a reviewed config change. Give heavy jobs their own purpose and limit:

```yaml
pii.guard:
  allowed-purposes: [customer-create, customer-lookup, customer-export]
  max-per-minute: { customer-export: 50000 }
```

Limits are per JVM, so multiply by your replica count. Writes (`encrypt`, `BlindIndex.of`) are not guarded: only operations that release plaintext or answer "does this value exist?" are.

## Plain Java (no Spring)

```java
EnvKeyProvider keys = EnvKeyProvider.fromSystemEnv(1, 1);   // PII_ENC_V1, PII_BIDX_V1
keys.verify();                                              // fail fast on missing or short keys

PiiAccessGuard guard = new PurposeGuard(Set.of("billing-lookup"), 500, Map.of());
CryptoService crypto = new CryptoService(keys, guard);
BlindIndex bidx = new BlindIndex(keys, 1, guard);

byte[] blob  = crypto.encrypt("alice@example.com");                        // store as BYTEA
byte[] index = bidx.of("email", BlindIndex.email(" Alice@Example.com "));   // store beside it

String plain = PiiAccess.call("billing-lookup", () -> crypto.decrypt(blob));
List<byte[]> candidates = PiiAccess.call("billing-lookup",
        () -> bidx.candidates("email", BlindIndex.email("alice@example.com")));
// then: SELECT ... WHERE email_bidx = ANY (?)  with candidates
```

`PiiAccessGuard.ALLOW_ALL` exists for unit tests only. Never wire it in production.

## Bulk reads and exports

Plaintext in bulk is exactly what the guard is there to slow down. For a report or export job, give it its own purpose with an explicit limit, keep it out of the request path, and have the change reviewed. If a job needs millions of rows decrypted, that is a conversation, not a config line.

## Your own key source

Extend `CachingKeyProvider` and return base64 (32 bytes) for a key name such as `enc_v1` or `bidx_v1`:

```java
public class SecretsManagerKeys extends CachingKeyProvider {
    private final SecretsClient client;

    public SecretsManagerKeys(SecretsClient client, int enc, int bidx) {
        super(enc, bidx);
        this.client = client;
    }

    @Override
    protected String fetch(String keyName) {
        return client.get("pii/" + keyName);      // base64 string, or null if absent
    }
}

@Bean(initMethod = "verify")
KeyProvider piiKeys(SecretsClient c, PiiCryptoProperties p) {
    return new SecretsManagerKeys(c, p.getKey().getCurrent(), p.getBidx().getCurrent());
}
```

Set `pii.key-provider: custom`. Keys are fetched once per version and cached in memory.
