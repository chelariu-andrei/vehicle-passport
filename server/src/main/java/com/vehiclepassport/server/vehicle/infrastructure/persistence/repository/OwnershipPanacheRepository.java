package com.vehiclepassport.server.vehicle.infrastructure.persistence.repository;

import com.vehiclepassport.server.vehicle.application.port.out.OwnershipRepositoryPort;
import com.vehiclepassport.server.vehicle.domain.exception.ConcurrentOwnershipChangeException;
import com.vehiclepassport.server.vehicle.domain.model.ClaimStatus;
import com.vehiclepassport.server.vehicle.domain.model.OwnershipClaim;
import com.vehiclepassport.server.vehicle.domain.model.OwnershipPeriod;
import com.vehiclepassport.server.vehicle.domain.model.Vin;
import com.vehiclepassport.server.vehicle.infrastructure.persistence.entity.OwnershipClaimEntity;
import com.vehiclepassport.server.vehicle.infrastructure.persistence.entity.OwnershipPeriodEntity;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Periods and claims share one adapter so the advisory lock, the flush ordering and the unique-violation mapping
 * live in one place.
 */
@ApplicationScoped
public class OwnershipPanacheRepository implements OwnershipRepositoryPort {

    @Inject
    EntityManager em;

    @Override
    public void lockVin(Vin vin) {
        // Wrapped in a count so the void result of the lock function never reaches the JDBC layer.
        em.createNativeQuery("select count(*) from (select pg_advisory_xact_lock(hashtext(:vin))) l")
                .setParameter("vin", vin.value())
                .getSingleResult();
        // Anything read before the lock may be stale once another transaction committed while this one waited;
        // drop the first-level cache so later reads see the committed state. Every save flushes, so nothing is lost.
        em.flush();
        em.clear();
    }

    @Override
    public Optional<OwnershipPeriod> findOpen(Vin vin) {
        return em.createQuery(
                        "from OwnershipPeriodEntity where vin = :vin and ownedTo is null", OwnershipPeriodEntity.class)
                .setParameter("vin", vin.value())
                .getResultStream()
                .findFirst()
                .map(this::toDomain);
    }

    @Override
    public Optional<OwnershipPeriod> findById(UUID id) {
        return Optional.ofNullable(em.find(OwnershipPeriodEntity.class, id)).map(this::toDomain);
    }

    @Override
    public List<OwnershipPeriod> findOpenByOwner(UUID ownerId) {
        return em
                .createQuery(
                        "from OwnershipPeriodEntity where ownerId = :owner and ownedTo is null " + "order by ownedFrom",
                        OwnershipPeriodEntity.class)
                .setParameter("owner", ownerId)
                .getResultList()
                .stream()
                .map(this::toDomain)
                .toList();
    }

    @Override
    public long countOpenByOwner(UUID ownerId) {
        return em.createQuery(
                        "select count(p) from OwnershipPeriodEntity p where p.ownerId = :owner "
                                + "and p.ownedTo is null",
                        Long.class)
                .setParameter("owner", ownerId)
                .getSingleResult();
    }

    @Override
    public void save(OwnershipPeriod period) {
        OwnershipPeriodEntity entity = em.find(OwnershipPeriodEntity.class, period.id());
        if (entity == null) {
            entity = new OwnershipPeriodEntity();
            entity.id = period.id();
        }
        entity.vin = period.vin().value();
        entity.ownerId = period.ownerId();
        entity.ownedFrom = period.from();
        entity.ownedTo = period.to();
        persistAndFlush(entity);
    }

    @Override
    public Optional<OwnershipClaim> findClaim(UUID id) {
        return Optional.ofNullable(em.find(OwnershipClaimEntity.class, id)).map(this::toDomain);
    }

    @Override
    public Optional<OwnershipClaim> findPendingClaim(Vin vin, UUID claimantId) {
        return em.createQuery(
                        "from OwnershipClaimEntity where vin = :vin and claimantId = :c and status = :s",
                        OwnershipClaimEntity.class)
                .setParameter("vin", vin.value())
                .setParameter("c", claimantId)
                .setParameter("s", ClaimStatus.PENDING.name())
                .getResultStream()
                .findFirst()
                .map(this::toDomain);
    }

    @Override
    public List<OwnershipClaim> findPendingClaims(Vin vin) {
        return em
                .createQuery(
                        "from OwnershipClaimEntity where vin = :vin and status = :s order by filedAt",
                        OwnershipClaimEntity.class)
                .setParameter("vin", vin.value())
                .setParameter("s", ClaimStatus.PENDING.name())
                .getResultList()
                .stream()
                .map(this::toDomain)
                .toList();
    }

    @Override
    public void save(OwnershipClaim claim) {
        OwnershipClaimEntity entity = em.find(OwnershipClaimEntity.class, claim.id());
        if (entity == null) {
            entity = new OwnershipClaimEntity();
            entity.id = claim.id();
        }
        entity.vin = claim.vin().value();
        entity.claimantId = claim.claimantId();
        entity.status = claim.status().name();
        entity.filedAt = claim.filedAt();
        entity.decidedAt = claim.decidedAt();
        persistAndFlush(entity);
    }

    /**
     * Flushes immediately: Hibernate would otherwise run the inserts of a transaction before its updates, so a
     * new open period could hit the not yet closed old one. It also makes a unique violation surface here, where
     * it can be mapped, instead of at commit.
     */
    private void persistAndFlush(Object entity) {
        try {
            em.persist(entity);
            em.flush();
        } catch (PersistenceException e) {
            if (UniqueViolations.isUniqueViolation(e)) {
                throw new ConcurrentOwnershipChangeException(
                        "The ownership of this vehicle was changed concurrently; retry", e);
            }
            throw e;
        }
    }

    private OwnershipPeriod toDomain(OwnershipPeriodEntity e) {
        return new OwnershipPeriod(e.id, new Vin(e.vin), e.ownerId, e.ownedFrom, e.ownedTo);
    }

    private OwnershipClaim toDomain(OwnershipClaimEntity e) {
        return new OwnershipClaim(
                e.id, new Vin(e.vin), e.claimantId, ClaimStatus.valueOf(e.status), e.filedAt, e.decidedAt);
    }

    @Override
    public void detachOwner(UUID ownerId, UUID tombstone) {
        em.flush();
        em.createNativeQuery("update vehicle_passport.ownership_period set owner_id = :tombstone "
                        + "where owner_id = :owner")
                .setParameter("tombstone", tombstone)
                .setParameter("owner", ownerId)
                .executeUpdate();
        em.createNativeQuery("delete from vehicle_passport.ownership_claim "
                        + "where claimant_id = :owner and status = 'PENDING'")
                .setParameter("owner", ownerId)
                .executeUpdate();
        em.createNativeQuery("update vehicle_passport.ownership_claim set claimant_id = :tombstone "
                        + "where claimant_id = :owner")
                .setParameter("tombstone", tombstone)
                .setParameter("owner", ownerId)
                .executeUpdate();
        em.clear();
    }
}
