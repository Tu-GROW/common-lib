# Access control

Annotation-based authorization for servlet services behind the gateway. Identity comes from the
`X-User-ID`, `X-User-Type` and `X-User-Roles` headers, so the service must not be reachable
directly. Needs no setup beyond the library dependency.

## Roles

```java
@AllowMerchant                          // or @AllowCustomer, @AllowAdmin
@PostMapping("/rules")
public ResponseEntity<?> createRules(...) { }

@RequiresRole({Roles.MERCHANT, Roles.ADMIN})   // any of
```

- Works on a method or a class. Method annotations replace class ones.
- Stacked shortcuts (`@AllowCustomer @AllowMerchant`) allow either.
- There is no implicit admin override.
- Failures: 401 without identity, 403 with the wrong role.

Role checks only **log** by default. Turn enforcement on with:

```yaml
iris:
  access:
    role-mode: enforce   # log-only (default) | enforce
```

## Ownership

```java
@RequiresOwnership(resource = "subscription", id = "#id", userType = "#userType")
public ResponseEntity<?> cancel(@PathVariable UserType userType, @PathVariable UUID id) { }
```

Provide one resolver bean per resource:

```java
@Component
class SubscriptionOwnership implements OwnershipResolver {
    public String resource() { return "subscription"; }
    public boolean isOwner(UUID id, Caller caller) { ... }
}
```

- `id` and `userType` are SpEL over the method arguments (`#request.subscriptionId()`).
- Ownership is always enforced: 401 without identity, 403 if `userType` is not the caller's,
  404 if not owned.

## Limits

Like other Spring AOP, calls from within the same bean are not checked, so annotate controllers.
Request binding and `@Valid` run before the check.
