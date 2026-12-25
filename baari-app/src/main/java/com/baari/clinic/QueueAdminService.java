package com.baari.clinic;

import com.baari.clinic.internal.DoctorRepository;
import com.baari.clinic.internal.ServiceQueueEntity;
import com.baari.clinic.internal.ServiceQueueRepository;
import com.baari.common.DuplicateException;
import com.baari.common.Ids;
import com.baari.common.InvalidRequestException;
import com.baari.common.NotFoundException;
import com.baari.common.Secrets;
import com.baari.common.ValidationPatterns;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

/**
 * Service queues of the caller's clinic. The front desk and the clinic admin may change them; all
 * staff of the clinic may read them. Queues are switched off rather than deleted.
 */
@Service
@Validated
public class QueueAdminService {

    /** 32 random bytes = 256 bits, for both the TV display key and the QR HMAC key. */
    private static final int SECRET_BYTES = 32;

    private final ServiceQueueRepository queues;
    private final DoctorRepository doctors;

    QueueAdminService(ServiceQueueRepository queues, DoctorRepository doctors) {
        this.queues = queues;
        this.doctors = doctors;
    }

    @Transactional(readOnly = true)
    public List<ServiceQueueView> list(StaffPrincipal caller) {
        UUID clinicId = Permissions.requireClinicMember(caller);
        return queues.findAllByClinicIdOrderBySlug(clinicId).stream()
                .map(ServiceQueueEntity::toView)
                .toList();
    }

    @Transactional(readOnly = true)
    public ServiceQueueView get(StaffPrincipal caller, UUID queueId) {
        UUID clinicId = Permissions.requireClinicMember(caller);
        return find(queueId, clinicId).toView();
    }

    @Transactional
    public CreatedQueue create(
            StaffPrincipal caller,
            @NotBlank @Size(max = 60) @Pattern(regexp = ValidationPatterns.SLUG) String slug,
            @Valid QueueDetails details) {
        UUID clinicId = Permissions.requireFrontDesk(caller);
        checkDoctors(clinicId, details);
        if (queues.existsByClinicIdAndSlug(clinicId, slug)) {
            throw linkNameTaken();
        }
        String displayKey = Secrets.randomToken(SECRET_BYTES);
        ServiceQueueEntity queue = new ServiceQueueEntity(
                Ids.newId(),
                clinicId,
                slug,
                details.name(),
                details.mode(),
                details.qrMode(),
                details.displayCodePrefix(),
                Secrets.sha256Hex(displayKey),
                Secrets.randomBytes(SECRET_BYTES));
        queue.assignDoctors(details.doctorIds());
        try {
            return new CreatedQueue(queues.saveAndFlush(queue).toView(), displayKey);
        } catch (DataIntegrityViolationException e) {
            throw linkNameTaken(); // the same form sent twice at once: the check above saw no queue yet
        }
    }

    private static DuplicateException linkNameTaken() {
        return new DuplicateException("A queue with this link name already exists in your clinic.");
    }

    @Transactional
    public ServiceQueueView update(StaffPrincipal caller, UUID queueId, @Valid QueueDetails details) {
        UUID clinicId = Permissions.requireFrontDesk(caller);
        ServiceQueueEntity queue = find(queueId, clinicId);
        checkDoctors(clinicId, details);
        queue.update(details.name(), details.mode(), details.qrMode(), details.displayCodePrefix());
        queue.assignDoctors(details.doctorIds());
        return queue.toView();
    }

    /** Switching off hides the queue and stops new days; a day that is already open can be finished. */
    @Transactional
    public ServiceQueueView setActive(StaffPrincipal caller, UUID queueId, boolean active) {
        UUID clinicId = Permissions.requireFrontDesk(caller);
        ServiceQueueEntity queue = find(queueId, clinicId);
        queue.setActive(active);
        return queue.toView();
    }

    /**
     * A new key for the waiting-room TV, for a clinic that lost the old one: only its hash is stored,
     * so it can't be shown again. TVs still using the old key need the new link.
     */
    @Transactional
    public CreatedQueue renewDisplayKey(StaffPrincipal caller, UUID queueId) {
        UUID clinicId = Permissions.requireFrontDesk(caller);
        ServiceQueueEntity queue = find(queueId, clinicId);
        String displayKey = Secrets.randomToken(SECRET_BYTES);
        queue.replaceDisplayKey(Secrets.sha256Hex(displayKey));
        return new CreatedQueue(queue.toView(), displayKey);
    }

    /**
     * Every doctor must belong to the caller's clinic. A foreign doctor id is reported as "not
     * found", like any other cross-tenant id. A SINGLE queue is served by one doctor, so it may
     * have at most one assigned (zero is allowed while the clinic is still being set up).
     */
    private void checkDoctors(UUID clinicId, QueueDetails details) {
        if (details.mode() == QueueMode.SINGLE && details.doctorIds().size() > 1) {
            throw new InvalidRequestException("A SINGLE queue can have at most one doctor.");
        }
        if (!details.doctorIds().isEmpty()
                && doctors.countByClinicIdAndIdIn(clinicId, details.doctorIds())
                        != details.doctorIds().size()) {
            throw new NotFoundException("Doctor");
        }
    }

    private ServiceQueueEntity find(UUID queueId, UUID clinicId) {
        return queues.findByIdAndClinicId(queueId, clinicId).orElseThrow(() -> new NotFoundException("Queue"));
    }
}
