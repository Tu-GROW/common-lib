# PII Encryption: wire format (v1)

[PII overview](README.md) · [Back to the main README](../../README.md)

Any implementation, in any language, must produce and accept exactly this. Use a vetted AES-GCM and HMAC library; never hand-roll primitives. Every implementation must pass the vectors at the bottom.

## Keys

- 32 random bytes each (`openssl rand -base64 32`), stored base64.
- Two independent key families: `enc_vN` (AES-256-GCM) and `bidx_vN` (HMAC-SHA256). Never reuse a key across families.
- `N` is 1 to 255 and fits one byte. Versions are immutable once used.

## Encrypted field ("blob")

```
[ 1 byte  key version N ][ 12 byte random nonce ][ ciphertext || 16 byte GCM tag ]
```

- AES-256-GCM, 96-bit random nonce (fresh per encryption), 128-bit tag, no AAD, UTF-8 plaintext.
- Decrypt: read N, select `enc_vN`, authenticate, decrypt. An authentication failure is a hard error, never partial output.
- Store as BYTEA/BLOB.

## Blind index ("bidx")

```
[ 1 byte  key version N ][ 32 byte HMAC-SHA256(bidx_vN, UTF8(field) || 0x00 || UTF8(normalizedValue)) ]
```

- `field` is the logical column name (`email`, `national_id`): the same value in different columns gives different indexes.
- Normalize first (the normalizer's output is part of the wire format: **never change an existing one**, add a new name):
  - `EMAIL`: trim + lower case (root locale)
  - `NATIONAL_ID`: trim
  - `PHONE_E164:<REGION>`: parse with libphonenumber using ISO region `<REGION>` as the default (only for numbers without a leading `+`), require `isPossibleNumber`, output E.164; extensions dropped; invalid input is an error. `PHONE_E164_STRICT:<REGION>` additionally requires `isValidNumber`.
  - Other languages: use that platform's libphonenumber port and check the phone vectors below. Pin the version: metadata updates can change what is possible or valid.
- Equality lookups try every version from `min-version` to `current`.

## Reference vectors

```
enc_v1  (base64) = AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8=    bytes 00 01 02 ... 1f
bidx_v1 (base64) = ICEiIyQlJicoKSorLC0uLzAxMjM0NTY3ODk6Ozw9Pj8=    bytes 20 21 22 ... 3f
```

Decrypt (the nonce here is 00..0b for the test only; real nonces are random):

```
blob (hex) = 01000102030405060708090a0b266ebf78a0a5a763ec2ce7e7d4c71b02eeb13438bcf297aba04675c1f322b9610e
plaintext  = "alice@example.com"
```

Blind index of field `email`, value `alice@example.com`, version 1:

```
bidx (hex) = 0136250368500b59c6871e3111b431a26aac6740cfd8cd289f8f968b9f8c6f2eb2
```

Phone normalizer vectors (`PHONE_E164:<REGION>`, lenient):

```
KE  "0712 345 678"         -> +254712345678
KE  "+254 712 345 678"     -> +254712345678
KE  "254712345678"         -> +254712345678
UG  "0712 345 678"         -> +256712345678     (same digits, different region, different number)
US  "(415) 555-2671"       -> +14155552671
GB  "020 7946 0958"        -> +442079460958
KE  "0712 345 678 ext. 12" -> +254712345678
KE  "abc", "", "12"        -> error
```
