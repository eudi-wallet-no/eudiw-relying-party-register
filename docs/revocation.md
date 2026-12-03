# Revocation

Revocation is permanent. When a user revokes a relying party, the register revokes its services and instances. When a user revokes a service, the register revokes its instances. When a user revokes an instance, the register also revokes its access and issuer certificates.

The register does not permit changes to a revoked relying party, service, or instance. This also applies to a service or instance under a revoked relying party, and to an instance under a revoked service. A user can still view the records.

Suspension of a service is different. The register does not issue new certificates for a suspended service. Suspension does not revoke its instances or their certificates. A system that checks only the certificate can still accept it.

The register and the certificate authority have separate databases. If revocation fails, some certificates can be revoked even if the register does not show the revocation. Try the same revocation again. Do not assume that clients see a certificate revocation immediately. Clients must check the certificate revocation information.

