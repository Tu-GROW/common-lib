# IRIS Common Library

Shared utilities and integrations for IRIS/Tu-GROW services. Everything is auto-configured by Spring Boot: add the dependency, set a few properties, and use it.

| Module | What it does |
|---|---|
| [Notification Client SDK](docs/notification-client.md) | Send notifications through the **notification-engine** (sync or async). |
| [Reference Generator](docs/reference-generator.md) | Short, human-readable, collision-free reference numbers (`ABQP30TZZC`) for receipts, invoices, orders and more. Built for 1B+ a day. |
| [PII Encryption](docs/pii/README.md) | Field-level encryption for personal data (emails, phones, national IDs), searchable without decrypting, with versioned keys and purpose-based access control. |
| [Access control](docs/access-control.md) | `@AllowCustomer`, `@AllowMerchant`, `@RequiresRole` and `@RequiresOwnership` annotations for role and ownership checks. |
| [Utilities](docs/utilities.md) | `UuidGenerator` (time-ordered UUID v7) and `ReadableFormat` (make any compact string easy to read). |

## Documentation

- [Notification Client SDK](docs/notification-client.md)
- [Reference Generator](docs/reference-generator.md)
- [Access Control](docs/access-control.md)
- [Utilities](docs/utilities.md)
- PII Encryption
  - [Overview and quick start](docs/pii/README.md)
  - [Usage](docs/pii/usage.md): entities, searching, purposes, normalizers, plain Java
  - [Configuration](docs/pii/configuration.md): properties, key sources, Vault
  - [Keys and rotation](docs/pii/keys-and-rotation.md): rotating keys, encrypting existing data
  - [Security](docs/pii/security.md): threat model and hardening
  - [Testing and troubleshooting](docs/pii/testing-and-troubleshooting.md): tests, errors, logging
  - [Wire format](docs/pii/spec.md): stored formats and test vectors

---

## Requirements

- Java 21+
- Spring Boot 3.2+

Some modules use optional dependencies that are not pulled in for you (for example `spring-boot-starter-webflux` for async notifications, `spring-boot-starter-aop` and `libphonenumber` for PII). Each module's page lists what it needs.

## Installation

Add the dependency to your `pom.xml`:

```xml
<dependency>
   <groupId>com.Tu-GROW.common</groupId>
   <artifactId>lib</artifactId>
   <version>1.1.0</version>
</dependency>
```

The library is hosted on GitHub Packages. Add the repository to your `pom.xml`:

```xml
<repositories>
   <repository>
      <id>github</id>
      <url>https://maven.pkg.github.com/Tu-GROW/common-lib</url>
   </repository>
</repositories>
```

And add your credentials to `~/.m2/settings.xml`:

```xml
<servers>
   <server>
      <id>github</id>
      <username>YOUR_GITHUB_USERNAME</username>
      <password>YOUR_GITHUB_TOKEN</password>
   </server>
</servers>
```
