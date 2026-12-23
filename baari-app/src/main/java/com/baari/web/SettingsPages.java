package com.baari.web;

import com.baari.clinic.ClinicSettings;
import com.baari.clinic.ClinicSettingsService;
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
    private final ClinicSettings standard;

    SettingsPages(
            ClinicSettingsService settings,
            @Value("${baari.eta.default-service-minutes}") int defaultServiceMinutes,
            @Value("${baari.queue.no-show-grace-minutes}") int noShowGraceMinutes,
            @Value("${baari.queue.recall-insert-offset}") int recallInsertOffset,
            @Value("${baari.queue.max-consecutive-priority}") int maxConsecutivePriority,
            @Value("${baari.queue.max-open-tokens}") int maxOpenTokens,
            @Value("${baari.queue.max-joins-per-phone}") int maxJoinsPerPhone,
            @Value("${baari.notifications.notify-ahead-count}") int notifyAheadCount) {
        this.settings = settings;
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
        return form(model, settings.get(caller));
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
            return form(model, form);
        }
        settings.update(caller, form);
        redirect.addFlashAttribute("flash", "Settings saved.");
        return "redirect:/admin/settings";
    }

    private String form(Model model, ClinicSettings form) {
        model.addAttribute("form", form);
        model.addAttribute("standard", standard);
        return "admin/settings";
    }
}
