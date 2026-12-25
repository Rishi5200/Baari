package com.baari.web;

import com.baari.clinic.ClinicAdminService;
import com.baari.clinic.ClinicDetails;
import com.baari.clinic.ClinicSettings;
import com.baari.clinic.ClinicSettingsService;
import com.baari.clinic.ClinicView;
import com.baari.clinic.StaffPrincipal;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** The clinic admin's settings form. An empty field means "use the standard value", shown beside it. */
@Controller
@RequestMapping("/admin/settings")
class SettingsPages {

    private final ClinicSettingsService settings;
    private final ClinicAdminService clinics;
    private final ClinicSettings standard;

    SettingsPages(
            ClinicSettingsService settings,
            ClinicAdminService clinics,
            @Value("${baari.eta.default-service-minutes}") int defaultServiceMinutes,
            @Value("${baari.queue.no-show-grace-minutes}") int noShowGraceMinutes,
            @Value("${baari.queue.recall-insert-offset}") int recallInsertOffset,
            @Value("${baari.queue.max-consecutive-priority}") int maxConsecutivePriority,
            @Value("${baari.queue.max-open-tokens}") int maxOpenTokens,
            @Value("${baari.queue.max-joins-per-phone}") int maxJoinsPerPhone,
            @Value("${baari.notifications.notify-ahead-count}") int notifyAheadCount) {
        this.settings = settings;
        this.clinics = clinics;
        this.standard = new ClinicSettings(
                defaultServiceMinutes,
                noShowGraceMinutes,
                recallInsertOffset,
                maxConsecutivePriority,
                maxOpenTokens,
                maxJoinsPerPhone,
                notifyAheadCount);
    }

    @GetMapping
    String show(StaffPrincipal caller, Model model) {
        return form(model, settings.get(caller), details(caller));
    }

    @PostMapping
    String save(
            StaffPrincipal caller,
            @Valid @ModelAttribute("form") ClinicSettings form,
            BindingResult result,
            Model model,
            RedirectAttributes redirect) {
        if (result.hasErrors()) {
            model.addAttribute("errors", FormErrors.of(result));
            return form(model, form, details(caller));
        }
        settings.update(caller, form);
        redirect.addFlashAttribute("flash", "Settings saved.");
        return "redirect:/admin/settings";
    }

    /** How the clinic presents itself to patients; a form of its own on the same page. */
    @PostMapping("/details")
    String saveDetails(
            StaffPrincipal caller,
            @Valid @ModelAttribute("details") ClinicDetails details,
            BindingResult result,
            Model model,
            RedirectAttributes redirect) {
        if (result.hasErrors()) {
            model.addAttribute("errors", FormErrors.of(result));
            return form(model, settings.get(caller), details);
        }
        clinics.updateMyClinic(caller, details);
        redirect.addFlashAttribute("flash", "Clinic details saved.");
        return "redirect:/admin/settings";
    }

    private ClinicDetails details(StaffPrincipal caller) {
        ClinicView clinic = clinics.myClinic(caller);
        return new ClinicDetails(clinic.name(), clinic.address(), clinic.phone());
    }

    private String form(Model model, ClinicSettings form, ClinicDetails details) {
        model.addAttribute("details", details);
        model.addAttribute("form", form);
        model.addAttribute("standard", standard);
        return "admin/settings";
    }
}
