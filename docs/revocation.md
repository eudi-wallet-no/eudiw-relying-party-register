# Revocation

Revocation is permanent and cascades down the hierarchy:

- Revoking a relying party revokes its services, their instances, and the access and issuer certificates of those instances.
- Revoking a service revokes its instances and their certificates.
- Revoking an instance revokes its access and issuer certificates.

The register does not permit changes to a revoked object or to an object under a revoked object. A user can still view the records. A revocation of an object that is already revoked does nothing.

The register and the certificate authority have separate databases. If revocation fails, some certificates can be revoked even if the register does not show the revocation. Try the same revocation again. Clients must check the certificate revocation information.

