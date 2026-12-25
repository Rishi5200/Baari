package com.baari.web;

import com.baari.clinic.PublicQueue;
import com.baari.clinic.QueueDirectory;
import com.baari.common.DomainException;
import com.baari.common.Ids;
import com.baari.common.NotFoundException;
import com.baari.common.QrCode;
import com.baari.eta.EtaService;
import com.baari.eta.JoinQueueView;
import com.baari.eta.PatientTokenView;
import com.baari.queue.IssuedToken;
import com.baari.queue.JoinRequest;
import com.baari.queue.PatientLanguage;
import com.baari.queue.PublicQueueView;
import com.baari.queue.QueueDayStatus;
import com.baari.queue.QueueQueryService;
import com.baari.queue.TokenActionService;
import com.baari.queue.TokenService;
import com.baari.queue.VisitType;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.ConstraintViolationException;
import java.time.Clock;
import java.util.Locale;
import java.util.UUID;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

/**
 * The patient's two pages (PLAN §2.2): the join page behind the QR code and the token page behind
 * the link they get after joining. No login; the queue slugs and the secret public code are the
 * only keys. Pages are plain HTML forms that work without JavaScript; the token page adds live
 * updates on top.
 *
 * <p>The join form carries an idempotency key made when the page was rendered, so a double tap or
 * a retry after a flaky connection returns the same token (PLAN §2.3 J5).
 */
@Controller
class PatientPages {

    /** Version of the privacy notice shown on the join page; stored with the token as the consent. */
    static final String CONSENT_VERSION = "v1";

    /** A person needs at least this long to fill in the join form (PLAN §9.3). */
    static final long MIN_FILL_MILLIS = 1500;

    private final QueueQueryService queries;
    private final TokenService tokens;
    private final TokenActionService actions;
    private final EtaService eta;
    private final QueueDirectory directory;
    private final DoctorCards doctorCards;
    private final ProblemText problemText;
    private final Clock clock;

    PatientPages(
            QueueQueryService queries,
            TokenService tokens,
            TokenActionService actions,
            EtaService eta,
            QueueDirectory directory,
            DoctorCards doctorCards,
            ProblemText problemText,
            Clock clock) {
        this.queries = queries;
        this.tokens = tokens;
        this.actions = actions;
        this.eta = eta;
        this.directory = directory;
        this.doctorCards = doctorCards;
        this.problemText = problemText;
        this.clock = clock;
    }

    @GetMapping("/j/{clinicSlug}/{queueSlug}")
    String joinPage(
            @PathVariable String clinicSlug,
            @PathVariable String queueSlug,
            @RequestParam(name = "t", required = false) Long qrWindow,
            @RequestParam(name = "sig", required = false) String qrSignature,
            Locale locale,
            Model model) {
        model.addAttribute("qrWindow", qrWindow);
        model.addAttribute("qrSignature", qrSignature);
        return renderJoin(clinicSlug, queueSlug, "", "", VisitType.NEW, Ids.newId(), locale, model);
    }

    @PostMapping("/j/{clinicSlug}/{queueSlug}")
    String join(
            @PathVariable String clinicSlug,
            @PathVariable String queueSlug,
            @RequestParam(defaultValue = "") String name,
            @RequestParam(defaultValue = "") String phone,
            @RequestParam(defaultValue = "NEW") VisitType visitType,
            @RequestParam(required = false) String consent,
            @RequestParam UUID idempotencyKey,
            Locale locale,
            @RequestParam(defaultValue = "") String website,
            @RequestParam(required = false) Long startedAt,
            @RequestParam(name = "t", required = false) Long qrWindow,
            @RequestParam(name = "sig", required = false) String qrSignature,
            Model model) {
        model.addAttribute("qrWindow", qrWindow);
        model.addAttribute("qrSignature", qrSignature);
        PublicQueueView queue = queries.publicQueue(clinicSlug, queueSlug);
        if (!website.isEmpty() || startedAt == null || clock.millis() - startedAt < MIN_FILL_MILLIS) {
            // looks like a bot; a person who was just very quick only has to send the form again
            model.addAttribute("formErrorKey", "join.error.bot");
            return renderJoin(clinicSlug, queueSlug, name, phone, visitType, idempotencyKey, locale, model);
        }
        if (consent == null) {
            model.addAttribute("formErrorKey", "join.error.consent");
            return renderJoin(clinicSlug, queueSlug, name, phone, visitType, idempotencyKey, locale, model);
        }
        try {
            IssuedToken issued = tokens.join(
                    queue.queueId(),
                    new JoinRequest(
                            name,
                            phone.isBlank() ? null : phone,
                            visitType,
                            CONSENT_VERSION,
                            idempotencyKey,
                            qrWindow,
                            qrSignature,
                            PatientLanguage.of(locale)));
            return "redirect:/t/" + issued.publicCode();
        } catch (DomainException e) {
            // Paused, closed, full, already in the queue, bad phone number: tell the patient on the form.
            model.addAttribute("formError", problemText.of(e, locale));
        } catch (ConstraintViolationException e) {
            model.addAttribute("formErrorKey", "join.error.invalid");
        }
        return renderJoin(clinicSlug, queueSlug, name, phone, visitType, idempotencyKey, locale, model);
    }

    private String renderJoin(
            String clinicSlug,
            String queueSlug,
            String name,
            String phone,
            VisitType visitType,
            UUID idempotencyKey,
            Locale locale,
            Model model) {
        PublicQueue details =
                directory.findBySlugs(clinicSlug, queueSlug).orElseThrow(() -> new NotFoundException("Queue"));
        model.addAttribute(
                "doctors", doctorCards.of(details.doctors(), details.info().timezone(), locale));
        JoinQueueView view = eta.joinQueueView(clinicSlug, queueSlug);
        PublicQueueView queue = view.queue();
        model.addAttribute("queue", queue);
        model.addAttribute("typicalWait", view.typicalWait());
        model.addAttribute("doctorStartsAt", view.doctorStartsAt());
        model.addAttribute("clinicSlug", clinicSlug);
        model.addAttribute("queueSlug", queueSlug);
        model.addAttribute("name", name);
        model.addAttribute("phone", phone);
        model.addAttribute("visitType", visitType);
        model.addAttribute("idempotencyKey", idempotencyKey);
        model.addAttribute("startedAt", clock.millis());
        model.addAttribute("canJoin", queue.status() == QueueDayStatus.OPEN);
        return "patient/join";
    }

    /** How often the token page loads itself again where scripts can't run. */
    static final int RELOAD_SECONDS = 30;

    @GetMapping("/t/{publicCode}")
    String tokenPage(@PathVariable String publicCode, Model model) {
        PatientTokenView patient = eta.patientView(publicCode);
        model.addAttribute("view", patient.token());
        model.addAttribute("eta", patient.eta());
        model.addAttribute("doctorStartsAt", patient.doctorStartsAt());
        model.addAttribute("publicCode", publicCode);
        model.addAttribute("reloadSeconds", RELOAD_SECONDS);
        // set by the notification module (TelegramPageAdvice); null while no bot is configured
        if (model.getAttribute("telegramBot") instanceof String bot) {
            // For people reading this on a computer. The link holds their secret code, so the image is
            // drawn into this page rather than served from an address of its own.
            model.addAttribute(
                    "telegramQr",
                    QrCode.encode("https://t.me/" + bot + "?start=" + publicCode)
                            .toSvg());
        }
        return "patient/token";
    }

    /** The token as a paper slip, for a patient added at the desk: number, and a QR code to follow it. */
    @GetMapping("/t/{publicCode}/slip")
    String slip(@PathVariable String publicCode, HttpServletResponse response, Model model) {
        model.addAttribute("token", queries.publicToken(publicCode));
        model.addAttribute(
                "clinicName",
                directory
                        .findPublic(queries.locate(publicCode).queueId())
                        .orElseThrow(() -> new NotFoundException("Token"))
                        .clinicName());
        String url = ServletUriComponentsBuilder.fromCurrentContextPath()
                .path("/t/{code}")
                .buildAndExpand(publicCode)
                .toUriString();
        model.addAttribute("qrSvg", QrCode.encode(url).toSvg());
        response.setHeader("Referrer-Policy", "no-referrer"); // the address holds the secret code
        return "patient/slip";
    }

    @PostMapping("/t/{publicCode}/cancel")
    String cancel(@PathVariable String publicCode) {
        try {
            actions.cancelByPatient(publicCode);
        } catch (DomainException e) {
            // Already served, cancelled or expired (409): the token page shows the real state.
        }
        return "redirect:/t/" + publicCode;
    }
}
