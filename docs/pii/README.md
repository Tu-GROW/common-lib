# PII Encryption

[Back to the main README](../../README.md)

Field-level encryption for personal data (emails, phone numbers, national IDs and similar) stored in your own database.

- **Encrypted per field.** AES-256-GCM, stored as `BYTEA`. In JPA it is one annotation on the field.
- **Searchable without decrypting.** A keyed blind index (HMAC-SHA256) per field gives exact-match lookups.
- **Versioned keys.** Every value records which key version wrote it, so keys can be rotated without downtime.
- **Purpose-based access control.** Decrypting and looking up are denied unless the calling code declares an allowed purpose. Each purpose has a rate limit, and every denial is logged.
- **Pluggable key source.** Environment variables, Vault KV, or your own.

Classes are in `com.iris.common.lib.crypto.pii`. Adjust the imports in the examples if your build places them in sub-packages.

**Pages:** [Usage](usage.md) · [Configuration](configuration.md) · [Keys and rotation](keys-and-rotation.md) · [Security](security.md) · [Testing and troubleshooting](testing-and-troubleshooting.md) · [Wire format](spec.md)

## Requirements

The library marks these dependencies optional, so add the ones you use to your service:

| Feature | Add |
|---|---|
| JPA field encryption (`PiiConverter`) | `spring-boot-starter-data-jpa` |
| `@PiiPurpose` | `spring-boot-starter-aop` |
| Phone normalizer (`Normalizer.phone(region)`) | `com.googlecode.libphonenumber:libphonenumber` |
| Keys from Vault (`pii.key-provider=vault`) | `spring-cloud-starter-vault-config` (or your own `VaultTemplate` bean) |

## Quick start

**1. Generate keys.** Two per version: one encrypts, one builds the blind indexes. Keep them in your secret store, identical on every instance of a service.

```bash
openssl rand -base64 32   # PII_ENC_V1
openssl rand -base64 32   # PII_BIDX_V1
```

**2. Configure.**

```yaml
pii:
  key.current: 1
  bidx: { current: 1, min-version: 1 }
  guard:
    allowed-purposes: [customer-create, customer-lookup]
```

Provide the keys as environment variables `PII_ENC_V1` and `PII_BIDX_V1`. The service fails at startup if they are missing or not 32 bytes.

**3. Create the table.** Encrypted values are `BYTEA`; every searchable field gets a blind-index column with an index.

```sql
CREATE TABLE IF NOT EXISTS pii.customer (
    id          UUID PRIMARY KEY,
    email       BYTEA NOT NULL,
    email_bidx  BYTEA NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS ix_customer_email_bidx ON pii.customer (email_bidx);
```

**4. Map the entity.**

```java
@Entity
@Table(schema = "pii", name = "customer")
public class Customer {

    @Id
    private UUID id = UuidGenerator.generateV7();

    @Convert(converter = PiiConverter.class)          // encrypted on write, decrypted on read
    @Column(name = "email", nullable = false)
    private String email;

    @Column(name = "email_bidx", nullable = false)    // what you search on
    private byte[] emailBidx;

    // getters and setters. No @Data or toString(): it would print PII.
}
```

**5. Write and search.** Declare a purpose on the method that touches PII.

```java
@Service
public class CustomerService {

    private final CustomerRepository repo;
    private final BlindIndex bidx;

    // constructor omitted

    @PiiPurpose("customer-create")
    @Transactional
    public Customer create(String email) {
        Customer c = new Customer();
        c.setEmail(email);                                                 // encrypted by the converter
        c.setEmailBidx(bidx.of("email", BlindIndex.email(email)));
        return repo.save(c);
    }

    @PiiPurpose("customer-lookup")                                         // loading an entity decrypts it
    @Transactional(readOnly = true)
    public Optional<Customer> findByEmail(String email) {
        return repo.findFirstByEmailBidxIn(bidx.candidates("email", BlindIndex.email(email)));
    }
}

public interface CustomerRepository extends JpaRepository<Customer, UUID> {
    Optional<Customer> findFirstByEmailBidxIn(Collection<byte[]> bidx);
}
```

That is the whole integration. [Usage](usage.md) covers phone numbers, plain Java, async code and custom key sources.

## What is stored

```
encrypted field  [1 byte key version][12 byte nonce][ciphertext + 16 byte tag]
blind index      [1 byte key version][32 byte HMAC-SHA256]
```

The version bytes are why keys rotate without a flag day. See [Keys and rotation](keys-and-rotation.md) and the [wire format](spec.md).

## Operating rules

- **Same keys on every instance** of a service (and on every service that reads the same data).
- **Keys never go in git or `application.yaml`.** Use the secret store. Back them up offline: lose the encryption key and the data is unrecoverable.
- **Never change a normalizer's output** once data is indexed with it. It silently breaks lookups for existing rows. Add a new normalizer and migrate instead.
- **Never log PII.** The library logs key names, purposes, counts and exception classes only. Keep it that way in your code, and keep `org.hibernate.orm.jdbc.bind` logging off.
- **Rotate through the approved process**, never by an ad hoc script on production data.
- **Equality search only.** No `LIKE`, ranges or prefixes on blind indexes, and do not index low-cardinality fields (gender, county): the index would reveal their distribution.

## Services that do not use PII

The auto-configuration is active as soon as the library is on the classpath, and it needs the two keys at startup. A service that does not use PII must either provide keys or exclude the configuration:

```yaml
spring:
  autoconfigure:
    exclude: com.iris.common.lib.crypto.pii.PiiCryptoAutoConfiguration   # use the fully qualified class name from your build
```
