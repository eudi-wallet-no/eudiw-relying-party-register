# Revocation

Revocation is permanent. It also revokes these dependent records:

- A relying party: its services, intended uses, instances, and their access and issuer certificates.
- A service: its intended uses, instances, and their certificates.
- An instance: its access and issuer certificates.

Revoked records and records below them can be viewed but not changed. An active intended use can still be revoked under a revoked relying party or service. Repeated revocation does not change the original revocation date. The certificate authority ignores certificates it has already revoked; the register records their revocation.

A suspended service and its intended uses can be revoked. The API returns an error for requests to suspend or activate a service.

## Concurrent changes

The register locks the relying party when it adds an intended use, issues a certificate, or revokes a record. This prevents new records from being missed by revocation. Other operations that need the same lock must wait until the transaction ends, including during certificate authority calls.

## Replace an intended use

A service can have multiple active intended uses. Adding one does not revoke the others. To replace an intended use:

1. Revoke the old record.
2. Create a new record.

There is no separate replacement operation. If creation fails, the old record stays revoked. The register keeps the old record and its data.

## Certificate revocation failures

The register and the certificate authority have separate databases. If revocation fails, certificates may be revoked even if the register does not show it. Try the revocation again. Clients must check the certificate revocation information.

