package com.baari.web;

import com.baari.clinic.DaysOff;
import com.baari.clinic.DoctorView;
import com.baari.clinic.PublicClinic;
import com.baari.clinic.QrMode;
import com.baari.clinic.QueueMode;
import com.baari.clinic.ServiceQueueView;
import com.baari.eta.EtaDisplay;
import com.baari.eta.EtaService;
import com.baari.eta.JoinQueueView;
import com.baari.queue.QueueDayStatus;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import org.springframework.stereotype.Component;

/** A clinic's doctors as patients see them: what each one treats, when they are in, and their queues. */
@Component
class DoctorCards {

    /**
     * @param initial a letter for the round badge beside the name
     * @param today today's sessions that aren't over yet, e.g. "9:30 am – 1:30 pm"
     * @param next when the doctor is in again, e.g. "Mon 28 Dec, 9:30 am"; null while {@code today}
     *     has something, or without a timetable
     * @param week the normal week, one line per run of equal days
     * @param daysOff e.g. "26 Dec – 28 Dec"; null unless some of them are still to come
     */
    record Card(
            String name,
            String initial,
            String speciality,
            String qualifications,
            List<String> treats,
            String about,
            Integer feeRupees,
            List<String> today,
            String next,
            List<String> week,
            String daysOff,
            List<Row> queues) {}

    /**
     * A queue the doctor serves.
     *
     * @param shared whoever of several doctors is free takes the next patient
     * @param scanOnly the code on the clinic's screen is needed, so there is no link to join from afar
     * @param status today's status, or null if the queue hasn't been opened today
     */
    record Row(
            String slug,
            String name,
            boolean shared,
            boolean scanOnly,
            QueueDayStatus status,
            int waiting,
            EtaDisplay typicalWait) {}

    private static final Pattern TITLE = Pattern.compile("^(dr|डॉ|डॉक्टर)[.\\s]+", Pattern.CASE_INSENSITIVE);

    private final EtaService eta;
    private final Clock clock;

    DoctorCards(EtaService eta, Clock clock) {
        this.eta = eta;
        this.clock = clock;
    }

    /** Every doctor of the clinic with the queues they serve and the wait in each. */
    List<Card> of(PublicClinic clinic, Locale locale) {
        List<ServiceQueueView> queues = clinic.queues();
        List<JoinQueueView> views = eta.joinQueueViews(
                clinic.clinic().slug(),
                queues.stream().map(ServiceQueueView::slug).toList());
        List<Row> rows = IntStream.range(0, queues.size())
                .mapToObj(i -> row(clinic, queues.get(i), views.get(i)))
                .toList();
        LocalDateTime now = now(clinic.clinic().timezone());
        return clinic.doctors().stream()
                .map(d -> card(
                        d,
                        IntStream.range(0, rows.size())
                                .filter(i -> queues.get(i).doctorIds().contains(d.id()))
                                .mapToObj(rows::get)
                                .toList(),
                        now,
                        locale))
                .toList();
    }

    /** Doctors without their queues, for the join page of one queue. */
    List<Card> of(List<DoctorView> doctors, ZoneId zone, Locale locale) {
        LocalDateTime now = now(zone);
        return doctors.stream().map(d -> card(d, List.of(), now, locale)).toList();
    }

    private LocalDateTime now(ZoneId zone) {
        return LocalDateTime.ofInstant(clock.instant(), zone);
    }

    private static Row row(PublicClinic clinic, ServiceQueueView queue, JoinQueueView view) {
        long active = clinic.doctors().stream()
                .filter(d -> queue.doctorIds().contains(d.id()))
                .count();
        return new Row(
                queue.slug(),
                queue.name(),
                queue.mode() == QueueMode.POOL && active > 1,
                queue.qrMode() == QrMode.ROTATING,
                view.queue().status(),
                view.queue().waiting(),
                view.typicalWait());
    }

    static Card card(DoctorView doctor, List<Row> queues, LocalDateTime now, Locale locale) {
        LocalTime time = now.toLocalTime();
        List<String> today = doctor.sessionsOn(now.toLocalDate()).stream()
                .filter(s -> s.end().isAfter(time))
                .map(HoursText::range)
                .toList();
        String next = today.isEmpty()
                ? doctor.nextStart(now)
                        .map(at -> DateTimeFormatter.ofPattern("EEE d MMM", locale)
                                        .format(at) + ", " + HoursText.clock(at.toLocalTime()))
                        .orElse(null)
                : null;
        return new Card(
                doctor.name(),
                initial(doctor.name()),
                doctor.profile().speciality(),
                doctor.profile().qualifications(),
                doctor.profile().treats(),
                doctor.profile().about(),
                doctor.profile().feeRupees(),
                today,
                next,
                HoursText.forPatients(doctor.hours(), locale),
                daysOff(doctor.daysOff(), now.toLocalDate(), locale),
                queues);
    }

    /** The days off in short, or null if there are none or they are over. */
    static String daysOff(DaysOff off, LocalDate today, Locale locale) {
        if (off == null || off.until().isBefore(today)) {
            return null;
        }
        DateTimeFormatter day = DateTimeFormatter.ofPattern("d MMM", locale);
        return off.from().equals(off.until())
                ? day.format(off.from())
                : day.format(off.from()) + " – " + day.format(off.until());
    }

    private static String initial(String name) {
        String bare = TITLE.matcher(name.strip()).replaceFirst("");
        return bare.isEmpty() ? "" : bare.substring(0, bare.offsetByCodePoints(0, 1));
    }
}
