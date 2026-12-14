# Reference Generator

[Back to the main README](../README.md)

Short, human-readable, collision-free reference numbers (M-Pesa style, for example `ABQP30TZZC`) for any entity: receipts, invoices, orders, payments. Built for 1B+ a day.

```
[year][month][day][7 chars = keyed permutation of the day's counter]

ABQP30TZZC     10 characters
ABQP30TZZC7    11 characters with the optional check character
```

- The date is UTC. The year character covers 2016 to 2047.
- The alphabet is Crockford base32 (no `I`, `L`, `O`, `U`), so refs are easy to read aloud and type.
- **Uniqueness:** a durable allocator leases disjoint counter blocks per UTC day, and a keyed Feistel bijection hides the sequence. Distinct counters always give distinct refs.

## Quick start

1. Create the counter table once (add it to your migrations):

   ```sql
   CREATE TABLE IF NOT EXISTS ref_counters (
       day        DATE   PRIMARY KEY,
       next_value BIGINT NOT NULL DEFAULT 0
   );
   ```

2. Set the master key (base64, at least 32 bytes, **the same on every instance**):

   ```yaml
   ref:
    generator:
     master-key: ${REF_MASTER_KEY}
   ```

3. Inject the generator, or annotate a field (next section):

   ```java
   @Autowired RefGenerator refs;

   String ref = refs.next();     // ABQP30TZZC
   ```

## Annotating entity fields

Annotate any `String` field and the ref is injected on insert, **only when the field is null**. A value you set yourself is never overwritten, and no counter value is used.

```java
@Entity
public class Receipt {
   @Id @GeneratedValue
   private Long id;

   @Reference(prefix = "RC-", display = RefDisplay.FORMATTED)
   @Column(name = "receipt_ref", length = 20, updatable = false, unique = true)
   private String receiptRef;          // stored: RC-ABQP30TZZC
}
```

| Attribute | Default | Effect |
|---|---|---|
| `prefix` | `""` | Text before the ref: `RC-ABQP30TZZC` |
| `suffix` | `""` | Text after the ref: `INV-ABQP30TZZC-KE` (with `prefix = "INV-"`) |
| `display` | `COMPACT` | `FORMATTED` shows the field grouped through `RefFormat` (see below). Never changes what is stored |

```java
@Reference                                                    // ABQP30TZZC
@Reference(prefix = "RC-")                                    // RC-ABQP30TZZC
@Reference(prefix = "INV-", suffix = "-KE")                   // INV-ABQP30TZZC-KE
@Reference(prefix = "RC-", display = RefDisplay.FORMATTED)    // stored RC-ABQP30TZZC, shown RC-ABQ-P30T-ZZC
```

- **Storage is always compact.** Size the column for prefix + suffix + 10 characters (11 with `check-char`).
- An entity can have several `@Reference` fields, each with its own prefix and suffix. Each gets a different ref.
- **Insert only.** Updates never touch the ref, so a partial update without it keeps the stored value.
- **JPA:** a Hibernate interceptor does the injection, with no `@EntityListeners` and no extra libraries. It runs alongside any interceptor you already configure. Turn it off with `ref.generator.inject-jpa=false`.
- **Spring Data JDBC:** a before-convert callback injects into new aggregates only. It is registered automatically when Spring Data JDBC is present.
- **Manual:** call `refInjector.inject(entity)` to fill null fields yourself (for example with `JdbcTemplate`).
- The field must be a non-final, non-static `String`. Records and other immutable entities cannot use it.

## Showing and looking up refs

Store the compact value; format it only for people. `RefFormat` is the ref-specific layer (prefix and suffix aware, validates input on the way back in):

```java
RefFormat.display("ABQP30TZZC");                                // ABQ-P30T-ZZC
RefFormat.display("ABQP30TZZC7");                               // ABQ-P30T-ZZC-7  (check character kept separate)
RefFormat.display("ABQP30TZZC", " ");                           // ABQ P30T ZZC

// field-aware: keeps prefix/suffix, groups only fields marked display = FORMATTED
RefFormat.display(Receipt.class, "receiptRef", receipt.getReceiptRef());   // RC-ABQ-P30T-ZZC

// what a person typed -> the stored value, or null if it is not a valid ref
String key = RefFormat.toStored(Receipt.class, "receiptRef", userInput);
```

A stored value that lacks the field's prefix or suffix (for example a row saved before the prefix was added) is still grouped when it is a bare 10/11-character ref; no affixes are added to it.

`toStored` accepts lower case, spaces or dashes, `O` for `0`, `I`/`L` for `1`, and an omitted prefix or suffix. It also rejects an impossible date or a wrong check character. Always look up with its result rather than raw input:

```java
String key = RefFormat.toStored(Receipt.class, "receiptRef", userInput);
if (key == null) {
        // not a valid ref: no database call needed
        }
```

Other helpers on `RefGenerator`: `isValid(input, hasCheckChar)`, `normalize(input)` and `dateOf(ref)` (the UTC issue date, for example to pick a partition).

## Configuration

| Property | Default | Description |
|---|---|---|
| `ref.generator.master-key` | none (required) | Base64, at least 32 bytes. Must be identical on every instance |
| `ref.generator.allocator` | `jdbc` | Where counter blocks are leased: `jdbc` or `jpa` (see below) |
| `ref.generator.block-size` | `1000000` | Counter values reserved per database round trip |
| `ref.generator.check-char` | `false` | Append an 11th check character that catches typos offline |
| `ref.generator.blocklist` | `SEX, ASS, KKK, HIV, TIT` | Substrings to skip. Setting it replaces the default list |
| `ref.generator.inject-jpa` | `true` | Auto-inject `@Reference` fields through Hibernate |
| `ref.generator.enabled` | `true` | Set `false` to switch the whole feature off |

Declare your own `RefGenerator`, `RefInjector` or `BlockAllocator` bean to override the defaults.

### Choosing the allocator

- **`jdbc` (default):** leases blocks over its own autocommit connection from the `DataSource` pool.
- **`jpa`:** leases through your `JpaTransactionManager`, in its own `REQUIRES_NEW` transaction on the app's `EntityManagerFactory`. Use it if your `DataSource` is not directly injectable (for example multi-tenant routing).

Either way the lease commits independently of your business transaction. If it joined that transaction, a rollback would rewind the counter and the same range could be leased twice. Keep the connection pool larger than your peak concurrent transactions, because a lease needs a second connection.

### Block size

A pod reserves `block-size` counter values in one database call, then issues refs locally with no database access. At 20% remaining it leases the next block in the background. Larger blocks mean fewer database calls and more tolerance of a database outage; a restart loses the unused part of a block, which is harmless (refs are unique, not gapless). The default suits roughly 1B refs a day.

## Operating rules

- **Same master key everywhere.** Every instance sharing a counter store must use the same key. Store it in your secret store, not in `application.yaml` or git. Rotate it only at a UTC day boundary with all instances restarted together.
- **The counter store must never go backwards.** Use synchronous commit with a synchronous standby (or a Raft-backed store), and never edit `ref_counters` by hand. A rewind can lease ranges that were already used.
- **A duplicate-key error is an incident.** Do not retry with a new ref. It means the allocator or key setup broke.
- **Add a unique index** on every ref column as the last line of defence.
- **Refs are immutable after insert.** `db/example/receipts.sql` shows a trigger that enforces it.
- **One generator, one counter stream.** All entities share it, so refs never collide across entity types. Do not create a generator per request.
- **Refs are identifiers, not secrets.** Do not use a ref alone as an access credential.
- **Year window.** Issuing stops at 00:00 UTC on 1 January 2048 (it fails closed and never duplicates). Plan the move to a longer format well before then.

`src/example` and `db/example` are illustrative and not part of the build.
