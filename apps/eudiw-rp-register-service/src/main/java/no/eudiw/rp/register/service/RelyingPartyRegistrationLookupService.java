package no.eudiw.rp.register.service;

import lombok.RequiredArgsConstructor;
import no.eudiw.rp.register.domain.WalletRelyingParty;
import no.eudiw.rp.register.domain.WalletRelyingPartyService;
import no.eudiw.rp.register.domain.relyingparty.RelyingPartyInstance;
import no.eudiw.rp.register.exception.BadRequestException;
import no.eudiw.rp.register.repository.RelyingPartyInstanceRepository;
import no.eudiw.rp.register.repository.WalletRelyingPartyRepository;
import no.eudiw.rp.register.repository.WalletRelyingPartyServiceRepository;
import org.springframework.stereotype.Service;

import java.util.Optional;
import java.util.UUID;

/**
 * Uses the caller's transaction to lock the owning party before reading a service or instance.
 */
@RequiredArgsConstructor
@Service
public class RelyingPartyRegistrationLookupService {

    private final WalletRelyingPartyRepository walletRelyingPartyRepository;
    private final WalletRelyingPartyServiceRepository walletRelyingPartyServiceRepository;
    private final RelyingPartyInstanceRepository relyingPartyInstanceRepository;

    public Optional<WalletRelyingPartyService> findActiveServiceForUpdate(UUID serviceId) {
        return walletRelyingPartyRepository.findByActiveServiceIdForUpdate(serviceId)
            .flatMap(party -> walletRelyingPartyServiceRepository.findActiveById(serviceId));
    }

    public Optional<WalletRelyingPartyService> findEditableServiceForUpdate(UUID serviceId) {
        Optional<WalletRelyingPartyService> service = findRevocableServiceForUpdate(serviceId);
        service.ifPresent(this::requireNotRevoked);

        return service;
    }

    public Optional<WalletRelyingPartyService> findRevocableServiceForUpdate(UUID serviceId) {
        return walletRelyingPartyRepository.findByServiceIdForUpdate(serviceId)
            .flatMap(party -> walletRelyingPartyServiceRepository.findById(serviceId));
    }

    public Optional<RelyingPartyInstance> findActiveInstanceForUpdate(UUID instanceId) {
        return walletRelyingPartyRepository.findByActiveInstanceIdForUpdate(instanceId)
            .flatMap(party -> relyingPartyInstanceRepository.findActiveRegistrationById(instanceId));
    }

    public Optional<RelyingPartyInstance> findEditableInstanceForUpdate(UUID instanceId) {
        Optional<RelyingPartyInstance> instance = findRevocableInstanceForUpdate(instanceId);
        instance.ifPresent(this::requireNotRevoked);

        return instance;
    }

    public Optional<RelyingPartyInstance> findRevocableInstanceForUpdate(UUID instanceId) {
        return lockInstanceOwner(instanceId)
            .flatMap(party -> relyingPartyInstanceRepository.findById(instanceId));
    }

    public Optional<WalletRelyingParty> lockInstanceOwner(UUID instanceId) {
        return walletRelyingPartyRepository.findByInstanceIdForUpdate(instanceId);
    }

    private void requireNotRevoked(WalletRelyingPartyService service) {
        if (!service.getWalletRelyingParty().isUsable()) {
            throw new BadRequestException("A revoked relying party cannot be changed");
        }

        if (WalletRelyingPartyService.STATUS_REVOKED.equals(service.getStatus())) {
            throw new BadRequestException("A revoked service cannot be changed");
        }
    }

    private void requireNotRevoked(RelyingPartyInstance instance) {
        requireNotRevoked(instance.getWalletRelyingPartyService());

        if (!instance.isActive()) {
            throw new BadRequestException("A revoked instance cannot be changed");
        }
    }
}
