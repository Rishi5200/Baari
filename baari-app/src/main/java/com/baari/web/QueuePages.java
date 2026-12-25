package com.baari.web;

import com.baari.clinic.CreatedQueue;
import com.baari.clinic.DoctorAdminService;
import com.baari.clinic.DoctorView;
import com.baari.clinic.PublicQueue;
import com.baari.clinic.QueueAdminService;
import com.baari.clinic.QueueDirectory;
import com.baari.clinic.ServiceQueueView;
import com.baari.clinic.StaffPrincipal;
import com.baari.common.DuplicateException;
import com.baari.common.InvalidRequestException;
import com.baari.common.NotFoundException;
import com.baari.common.QrCode;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

/** Queue list and forms. Rules live in {@link QueueAdminService}. */
@Controller
@RequestMapping("/admin/queues")
class QueuePages {

    private final QueueAdminService queues;
    private final DoctorAdminService doctors;
    private final QueueDirectory directory;

    QueuePages(QueueAdminService queues, DoctorAdminService doctors, QueueDirectory directory) {
        this.queues = queues;
        this.doctors = doctors;
        this.directory = directory;
    }

    /**
     * Print view for the poster at the clinic door (PLAN section 12, Phase 3): a QR code for the
     * static join link, drawn as inline SVG so it prints sharp at any size (ADR 0017), and the same
     * link as text for anyone without a camera app.
     */
    @GetMapping("/{id}/poster")
    String poster(StaffPrincipal caller, @PathVariable UUID id, Model model) {
        queues.get(caller, id); // clinic check
        PublicQueue queue = directory.findPublic(id).orElseThrow(() -> new NotFoundException("Queue"));
        String joinUrl = ServletUriComponentsBuilder.fromCurrentContextPath()
                .path("/j/{clinic}/{queue}")
                .buildAndExpand(queue.clinicSlug(), queue.info().queue().slug())
                .toUriString();
        model.addAttribute("queue", queue);
        model.addAttribute("joinUrl", joinUrl);
        model.addAttribute("qrSvg", QrCode.encode(joinUrl).toSvg());
        return "admin/poster";
    }

    @GetMapping
    String list(StaffPrincipal caller, Model model) {
        model.addAttribute("queues", queues.list(caller));
        Map<UUID, String> doctorNames =
                doctors.list(caller).stream().collect(Collectors.toMap(DoctorView::id, DoctorView::name));
        model.addAttribute("doctorNames", doctorNames);
        return "admin/queues";
    }

    @GetMapping("/new")
    String newForm(StaffPrincipal caller, Model model) {
        List<String> letters = queues.list(caller).stream()
                .map(ServiceQueueView::displayCodePrefix)
                .toList();
        return form(caller, model, null, QueueForm.empty(letters));
    }

    /**
     * Renders the result directly instead of redirecting: the TV display key is shown exactly once
     * and must not travel through a URL or a flash attribute stored in the session.
     */
    @PostMapping
    String create(
            StaffPrincipal caller, @Valid @ModelAttribute("form") QueueForm form, BindingResult result, Model model) {
        Map<String, String> errors = FormErrors.of(result);
        String slug = errors.isEmpty() ? form.slugOrFromName() : "";
        if (errors.isEmpty() && slug.isEmpty()) {
            errors.put("slug", "Please type a link name in English letters.");
        }
        if (!errors.isEmpty()) {
            model.addAttribute("errors", errors);
            return form(caller, model, null, form);
        }
        try {
            return displayKey(model, queues.create(caller, slug, form.toDetails()), true);
        } catch (DuplicateException | InvalidRequestException e) {
            model.addAttribute("formError", e.getMessage());
            return form(caller, model, null, form);
        }
    }

    @GetMapping("/{id}/edit")
    String editForm(StaffPrincipal caller, @PathVariable UUID id, Model model) {
        return form(caller, model, id, QueueForm.of(queues.get(caller, id)));
    }

    @PostMapping("/{id}")
    String update(
            StaffPrincipal caller,
            @PathVariable UUID id,
            @Valid @ModelAttribute("form") QueueForm form,
            BindingResult result,
            Model model,
            RedirectAttributes redirect) {
        if (result.hasErrors()) {
            model.addAttribute("errors", FormErrors.of(result));
            return form(caller, model, id, form);
        }
        try {
            queues.update(caller, id, form.toDetails());
        } catch (InvalidRequestException e) {
            model.addAttribute("formError", e.getMessage());
            return form(caller, model, id, form);
        }
        redirect.addFlashAttribute("flash", "Queue saved.");
        return "redirect:/admin/queues";
    }

    @PostMapping("/{id}/active")
    String setActive(
            StaffPrincipal caller, @PathVariable UUID id, @RequestParam boolean active, RedirectAttributes redirect) {
        queues.setActive(caller, id, active);
        redirect.addFlashAttribute("flash", active ? "Queue turned on." : "Queue turned off.");
        return "redirect:/admin/queues";
    }

    /** Rendered directly for the same reason as in {@link #create}. */
    @PostMapping("/{id}/display-key")
    String renewDisplayKey(StaffPrincipal caller, @PathVariable UUID id, Model model) {
        return displayKey(model, queues.renewDisplayKey(caller, id), false);
    }

    private static String displayKey(Model model, CreatedQueue created, boolean isNew) {
        model.addAttribute("created", created);
        model.addAttribute("isNew", isNew);
        model.addAttribute(
                "tvUrl",
                ServletUriComponentsBuilder.fromCurrentContextPath()
                        .path("/display/{id}")
                        .queryParam("key", "{key}")
                        .buildAndExpand(created.queue().id(), created.displayKey())
                        .toUriString());
        return "admin/queue-created";
    }

    private String form(StaffPrincipal caller, Model model, UUID queueId, QueueForm form) {
        model.addAttribute("queueId", queueId);
        // On edit the slug is fixed (it is printed on QR posters), so show the stored one.
        if (queueId != null) {
            String slug = queues.get(caller, queueId).slug();
            form = new QueueForm(
                    slug, form.name(), form.mode(), form.qrMode(), form.displayCodePrefix(), form.doctorIds());
        }
        model.addAttribute("form", form);
        model.addAttribute("doctors", doctors.list(caller));
        return "admin/queue-form";
    }
}
