package com.baari.web;

import com.baari.clinic.ClinicAdminService;
import com.baari.clinic.ClinicView;
import com.baari.clinic.DoctorAdminService;
import com.baari.clinic.DoctorDetails;
import com.baari.clinic.DoctorView;
import com.baari.clinic.QueueAdminService;
import com.baari.clinic.StaffPrincipal;
import com.baari.common.InvalidRequestException;
import jakarta.validation.Valid;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** Doctor list and forms. All rules live in {@link DoctorAdminService}; this only maps HTTP. */
@Controller
@RequestMapping("/admin/doctors")
class DoctorPages {

    private final DoctorAdminService doctors;
    private final QueueAdminService queues;
    private final ClinicAdminService clinics;
    private final Clock clock;

    DoctorPages(DoctorAdminService doctors, QueueAdminService queues, ClinicAdminService clinics, Clock clock) {
        this.doctors = doctors;
        this.queues = queues;
        this.clinics = clinics;
        this.clock = clock;
    }

    @GetMapping
    String list(StaffPrincipal caller, Model model) {
        model.addAttribute("doctors", doctors.list(caller));
        Set<UUID> inAQueue = queues.list(caller).stream()
                .filter(q -> q.active())
                .flatMap(q -> q.doctorIds().stream())
                .collect(Collectors.toSet());
        model.addAttribute("inAQueue", inAQueue);
        ClinicView clinic = clinics.myClinic(caller);
        model.addAttribute("clinicSlug", clinic.slug());
        model.addAttribute("today", LocalDate.ofInstant(clock.instant(), clinic.timezone()));
        return "admin/doctors";
    }

    @GetMapping("/new")
    String newForm(Model model) {
        return form(model, null, DoctorForm.empty());
    }

    @PostMapping
    String create(
            StaffPrincipal caller,
            @Valid @ModelAttribute("form") DoctorForm form,
            BindingResult result,
            Model model,
            RedirectAttributes redirect) {
        Optional<DoctorDetails> details = read(form, result);
        if (details.isEmpty()) {
            model.addAttribute("errors", FormErrors.of(result));
            return form(model, null, form);
        }
        doctors.create(caller, details.get());
        redirect.addFlashAttribute("flash", "Doctor added. Next, put them in a queue under Queue setup.");
        return "redirect:/admin/doctors";
    }

    @GetMapping("/{id}/edit")
    String editForm(StaffPrincipal caller, @PathVariable UUID id, Model model) {
        DoctorView doctor = doctors.get(caller, id);
        LocalDate today =
                LocalDate.ofInstant(clock.instant(), clinics.myClinic(caller).timezone());
        return form(model, doctor.id(), DoctorForm.of(doctor, today));
    }

    @PostMapping("/{id}")
    String update(
            StaffPrincipal caller,
            @PathVariable UUID id,
            @Valid @ModelAttribute("form") DoctorForm form,
            BindingResult result,
            Model model,
            RedirectAttributes redirect) {
        Optional<DoctorDetails> details = read(form, result);
        if (details.isEmpty()) {
            model.addAttribute("errors", FormErrors.of(result));
            return form(model, id, form);
        }
        doctors.update(caller, id, details.get());
        redirect.addFlashAttribute("flash", "Doctor saved.");
        return "redirect:/admin/doctors";
    }

    @PostMapping("/{id}/active")
    String setActive(
            StaffPrincipal caller, @PathVariable UUID id, @RequestParam boolean active, RedirectAttributes redirect) {
        doctors.setActive(caller, id, active);
        redirect.addFlashAttribute("flash", active ? "Doctor activated." : "Doctor deactivated.");
        return "redirect:/admin/doctors";
    }

    /** The form as the service wants it, or empty with the reasons in {@code result}. */
    private static Optional<DoctorDetails> read(DoctorForm form, BindingResult result) {
        if (result.hasErrors()) {
            return Optional.empty();
        }
        // the clinic module decides what makes sense; the form shows its message beside the field
        check(result, "hours", form::workingHours);
        check(result, "treats", form::profile);
        check(result, "offFrom", form::daysOff);
        return result.hasErrors() ? Optional.empty() : Optional.of(form.toDetails());
    }

    private static void check(BindingResult result, String field, Supplier<?> value) {
        try {
            value.get();
        } catch (InvalidRequestException e) {
            result.addError(new FieldError("form", field, e.getMessage()));
        }
    }

    private static String form(Model model, UUID doctorId, DoctorForm form) {
        model.addAttribute("doctorId", doctorId);
        model.addAttribute("form", form);
        return "admin/doctor-form";
    }
}
