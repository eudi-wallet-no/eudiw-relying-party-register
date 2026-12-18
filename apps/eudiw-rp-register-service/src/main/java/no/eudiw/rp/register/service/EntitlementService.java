package no.eudiw.rp.register.service;

import lombok.RequiredArgsConstructor;
import no.eudiw.rp.register.domain.Entitlement;
import no.eudiw.rp.register.repository.EntitlementRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@RequiredArgsConstructor
@Service
public class EntitlementService {

    private final EntitlementRepository entitlementRepository;

    @Transactional(readOnly = true)
    public List<Entitlement> findAllEntitlements(boolean includeInactive) {
        return includeInactive
            ? entitlementRepository.findAll()
            : entitlementRepository.findAllByActive(true);
    }

}
