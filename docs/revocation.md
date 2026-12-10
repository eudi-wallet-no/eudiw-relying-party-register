# Revocation

Revocation is permanent and cascades down the hierarchy:

- Revoking a relying party revokes its services, their intended uses and instances, and the access and issuer certificates of those instances.
- Revoking a service revokes its intended uses, instances, and their certificates.
- Revoking an instance revokes its access and issuer certificates.

The register does not permit changes to a revoked object or to an object under a revoked object. A user can still view the records. Revocation is an exception: a user can revoke an intended use that is still active under a revoked relying party or service. The revocation closes the intended use. A new revocation of an object that is already revoked does not change its original revocation date. The certificate authority ignores certificates that it has already revoked, and the register records the revocation.

Status does not stop revocation. A user can revoke the intended uses of a suspended service, and a user can revoke a suspended service. A user cannot suspend or activate a service now; the API returns an error for these operations.

The register and the certificate authority have separate databases. If revocation fails, some certificates can be revoked even if the register does not show the revocation. Try the same revocation again. Clients must check the certificate revocation information.

