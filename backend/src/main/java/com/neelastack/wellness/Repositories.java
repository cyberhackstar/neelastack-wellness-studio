package com.neelastack.wellness;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

interface BatchRepository extends JpaRepository<Batch, String> {
    /** Row lock: concurrent sign-ups for one batch queue here, so it cannot overfill. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Batch b where b.id = :id")
    Optional<Batch> lock(String id);
}

interface RegistrationRepository extends JpaRepository<Registration, Long> {
    long countByKindAndBatch(String kind, String batch);
    boolean existsByKindAndOfferAndPhone(String kind, String offer, String phone);
    List<Registration> findAllByOrderByCreatedAtDesc();
}

interface ClassRepository extends JpaRepository<ClassSlot, Long> {}
