# Utilities

[Back to the main README](../README.md)

## UuidGenerator

`com.iris.common.lib.utils.UuidGenerator` generates RFC 9562 UUID version 7 identifiers. They are time-ordered (they embed a 48-bit millisecond timestamp), unlike the fully random UUID v4 produced by `UUID.randomUUID()`. Use it wherever a new UUID is generated in application code (entity IDs, request IDs, idempotency keys, etc.) instead of `UUID.randomUUID()`, so identifiers sort by creation time and improve database index locality.

Backed by JUG (`com.fasterxml.uuid:java-uuid-generator`), which also guarantees monotonic ordering for UUIDs generated within the same millisecond.

```java
UUID id = UuidGenerator.generateV7();
```

## ReadableFormat

A general utility that makes any compact string easy to read, say aloud and type: phone numbers, card numbers, account numbers, big numbers, licence keys. It knows nothing about refs. Instances are immutable and thread-safe.

```java
ReadableFormat.groups(3, 4, 3).apply("ABQP30TZZC");                  // ABQ-P30T-ZZC
ReadableFormat.every(4).separator(" ").apply("4111111111111111");    // 4111 1111 1111 1111
ReadableFormat.every(3).separator(",").fromEnd().apply("1234567");   // 1,234,567
ReadableFormat.groups(4, 3, 3).separator(" ").apply("0712345678");   // 0712 345 678
ReadableFormat.groups(3, 4, 3).upperCase().apply("abqp30tzzc");      // ABQ-P30T-ZZC
```

| Method | Effect |
|---|---|
| `groups(int...)` | Explicit group sizes in order. Leftover characters form one final group; unused sizes are skipped when the value runs out |
| `every(int)` | Uniform groups; the last group holds the remainder |
| `separator(String)` | Any string, including empty or multi-character. Default `-` |
| `fromEnd()` | Group from the right, so the remainder lands at the front |
| `upperCase()` / `lowerCase()` | Convert case when applying or stripping |
| `apply(String)` | The readable form. Null returns null |
| `strip(String)` | Reverse: drops whitespace and the separator characters, so you can compare what a person typed |

```java
var card = ReadableFormat.every(4).separator(" ");
card.strip("4111 1111 1111 1111");      // 4111111111111111
```

`ReadableFormat` only changes how a value looks; it does not validate it. For anything with a check digit or a fixed alphabet, validate after `strip`. For references, use `RefFormat`, which adds prefix and suffix handling and validation.
