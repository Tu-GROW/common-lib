# PII Encryption: keys and rotation

[PII overview](README.md) · [Back to the main README](../../README.md)

## Key versions

Every encrypted value and every blind index starts with a version byte. A key version is immutable once data has been written with it. You can have many versions configured; the **current** version is the one used for new writes, and older ones are kept so existing rows still decrypt.

There are two independent key families:

| Family | Property for new writes | Rotating it means |
|---|---|---|
| Encryption (`enc_vN`) | `pii.key.current` | Re-encrypting rows (the value itself is unchanged) |
| Blind index (`bidx_vN`) | `pii.bidx.current` | Recomputing the index of every row, which requires decrypting each value inside the library |

## Rotating the encryption key

1. Add the new key (`PII_ENC_V2`, or `vault kv patch ... enc_v2=...`). Keep v1.
2. Set `pii.key.current: 2` and deploy **every** instance. New writes use v2; old rows still decrypt because the version byte selects the key.
3. Run the rewrite job (below) to re-encrypt the old rows.
4. Verify nothing is left on v1:

```sql
SELECT count(*) FROM pii.customer
WHERE get_byte(email, 0) < 2 OR get_byte(phone, 0) < 2;      -- must be 0
```

5. Retire v1 only after the count is 0 **and** your backup retention has passed. Old backups contain v1 ciphertext. Archive the v1 key offline until they expire.

## Rotating the blind-index key

1. Add `bidx_v2`, set `pii.bidx.current: 2`, deploy every instance. Writes use v2; lookups try v1 and v2 (`pii.bidx.min-version` stays `1`).
2. Run the rewrite job: it recomputes the index for rows still on v1.
3. Verify with `get_byte(email_bidx, 0) < 2`.
4. Set `pii.bidx.min-version: 2`, deploy, then retire `bidx_v1`.

Both rotations can run in one pass: bump both versions, deploy, run the job once.

## The rewrite job

The library supplies the primitives; **who may rotate, how the work is split across workers and how it is approved are not part of the library**. Keep that orchestration in a separate, locked-down deployable.

The primitives:

- `crypto.reencrypt(blob)`: returns the same array if it is already on the current key, otherwise a new blob under the current key. Plaintext never leaves the library, so it is not purpose-guarded.
- `crypto.bidxOfEncrypted(bidx, field, blob, Normalizer.EMAIL, targetBidxVersion)`: recomputes a blind index from ciphertext. The normalizer is a fixed enum, so no caller code sees the decrypted value.

```java
// raw BYTEA in, raw BYTEA out. Never go through the entity converter: it sees the same
// plaintext before and after, so the ORM would write nothing.
byte[] email = crypto.reencrypt(row.email());
byte[] emailBidx = BlindIndex.version(row.emailBidx()) < targetBidx
        ? crypto.bidxOfEncrypted(bidx, "email", email, Normalizer.EMAIL, targetBidx)
        : row.emailBidx();
```

For anything beyond a small table, the job must be:

- **Batched and resumable**: key by id range, only touch rows still on an old version (it makes retries harmless), keep a cursor.
- **Throttled**: it rewrites every row, so watch WAL volume, dead tuples and replica lag. At 100M rows measure rows/s on a copy first.
- **Approved**: require several approvers before it runs, and log who ran what.
- **Verified** with the SQL above before any key is retired.

Use `FOR UPDATE SKIP LOCKED` so it does not fight live traffic.

## Changing how values are normalized

Blind indexes are computed from normalized values, so changing a normalizer (or a `libphonenumber` upgrade that changes results) silently breaks lookups for existing rows. Never edit an existing normalizer. Add a new one and migrate: either rotate the blind-index key, or look up both forms during the transition:

```java
bidx.candidates("phone", List.of(oldForm, newForm));
```

Pin `libphonenumber`, bump it deliberately, and run the phone tests plus a sample of real (anonymized) numbers first.

## Encrypting existing plaintext data

The rewrite job only handles rows that are already encrypted. First-time encryption is an expand, backfill, switch, contract migration, so the app keeps working throughout.

1. **Expand.** Add nullable encrypted and index columns next to the plaintext (metadata-only, fast):

```sql
ALTER TABLE pii.customer
  ADD COLUMN IF NOT EXISTS email_enc  BYTEA,
  ADD COLUMN IF NOT EXISTS email_bidx BYTEA;
CREATE INDEX CONCURRENTLY IF NOT EXISTS ix_customer_email_bidx ON pii.customer (email_bidx);
```

2. **Dual-write.** Deploy the app so new and updated rows write plaintext and encrypted values. Reads still use plaintext. This stops the set of unencrypted rows from growing.
3. **Backfill.** A batch job, batched and throttled like the rewrite job:

```sql
SELECT id, email FROM pii.customer
WHERE id > :cursor AND email_enc IS NULL AND email IS NOT NULL
ORDER BY id LIMIT 2000 FOR UPDATE SKIP LOCKED
```

   For each row set `email_enc = crypto.encrypt(email)` and `email_bidx = bidx.of("email", Normalizer.EMAIL.apply(email))`. `encrypt` and `of` are not purpose-guarded. It is idempotent and resumable because it only touches rows with `email_enc IS NULL`. A temporary partial index `ON (id) WHERE email_enc IS NULL` keeps "what is left" cheap.
4. **Verify.** No rows left with a null `email_enc`, then decrypt a sample (or every row in an approved verify job with its own purpose and limit) and compare with the plaintext.
5. **Switch reads** to the encrypted columns (converter plus blind-index lookups). Keep dual-write for a rollback window.
6. **Contract.** Stop writing plaintext and drop the plaintext columns.

Before you start:

- **Duplicates after normalization.** `A@x.com` and `a@x.com` collapse to the same index. Check first: `SELECT lower(trim(email)), count(*) FROM ... GROUP BY 1 HAVING count(*) > 1`, especially if you plan a unique index on the blind index.
- **Bad values.** An invalid phone number throws under the E.164 normalizer. The backfill should write failed rows to a quarantine table and continue, not abort. Decide the policy for them up front.
- **Plaintext survives dropping the column.** It stays in old row versions, backups, WAL archives, replicas, logs, search indexes, caches and warehouse copies. Rewrite the table (`pg_repack` or `VACUUM FULL`), let old backups expire or purge them, and clean downstream copies. Until you do, the migration has not removed the plaintext.
