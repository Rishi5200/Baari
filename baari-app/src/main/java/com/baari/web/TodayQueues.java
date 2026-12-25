package com.baari.web;

import com.baari.clinic.DoctorAdminService;
import com.baari.clinic.DoctorView;
import com.baari.clinic.QueueAdminService;
import com.baari.clinic.StaffPrincipal;
import com.baari.clinic.StaffRole;
import com.baari.queue.Board;
import com.baari.queue.QueueDayStatus;
import com.baari.queue.QueueQueryService;
import com.baari.queue.StaffTokenView;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.springframework.stereotype.Component;

/** What the staff home page shows: the caller's queues and how each one is doing right now. */
@Component
class TodayQueues {

    /**
     * @param status today's status, or null if the queue hasn't been opened today
     * @param nowServing codes of the patients called or with the doctor
     */
    record Card(
            UUID id, String name, List<String> doctors, QueueDayStatus status, List<String> nowServing, int waiting) {}

    private final QueueAdminService queues;
    private final DoctorAdminService doctors;
    private final QueueQueryService queries;

    TodayQueues(QueueAdminService queues, DoctorAdminService doctors, QueueQueryService queries) {
        this.queues = queues;
        this.doctors = doctors;
        this.queries = queries;
    }

    /** The queues this person can run: all of the clinic's, or for a doctor only their own. */
    List<Card> of(StaffPrincipal caller) {
        List<DoctorView> clinicDoctors = doctors.list(caller);
        return queues.list(caller).stream()
                .filter(q -> caller.role() != StaffRole.DOCTOR
                        || (caller.doctorId() != null && q.doctorIds().contains(caller.doctorId())))
                .flatMap(q -> {
                    Board board = queries.board(caller, q.id());
                    boolean running = board.day() != null && board.day().status() != QueueDayStatus.CLOSED;
                    if (!q.active() && !running) {
                        return Stream.empty(); // switched off, and nobody left to serve
                    }
                    return Stream.of(new Card(
                            q.id(),
                            q.name(),
                            clinicDoctors.stream()
                                    .filter(d -> d.active() && q.doctorIds().contains(d.id()))
                                    .map(DoctorView::name)
                                    .toList(),
                            board.day() == null ? null : board.day().status(),
                            Stream.concat(board.called().stream(), board.inConsultation().stream())
                                    .map(StaffTokenView::displayCode)
                                    .toList(),
                            board.waiting().size()));
                })
                .toList();
    }
}
