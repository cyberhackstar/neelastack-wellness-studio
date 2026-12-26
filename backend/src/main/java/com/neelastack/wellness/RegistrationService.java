package com.neelastack.wellness;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class RegistrationService {
    private final BatchRepository batches;
    private final RegistrationRepository registrations;

    RegistrationService(BatchRepository batches, RegistrationRepository registrations) {
        this.batches = batches;
        this.registrations = registrations;
    }

    @Transactional
    public void register(RegistrationRequest r) {
        boolean challenge = r.kind().equals("challenge");
        String offer = challenge ? "challenge" : r.offer().strip();
        String phone = r.phone().replace(" ", "");
        String batch = null;
        Batch locked = null;
        if (challenge) {
            locked = batches.lock(r.batch() == null ? "" : r.batch())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "unknown_batch"));
            batch = locked.getId();
        }
        // A repeat sign-up is accepted silently, so nobody can probe who has registered.
        if (registrations.existsByKindAndOfferAndPhone(r.kind(), offer, phone)) {
            return;
        }
        if (locked != null && registrations.countByKindAndBatch("challenge", batch) >= locked.getCapacity()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "batch_full");
        }
        String email = r.email() == null || r.email().isBlank() ? null : r.email().strip();
        registrations.save(new Registration(r.kind(), offer, batch, r.name().strip(), phone, email));
    }
}
