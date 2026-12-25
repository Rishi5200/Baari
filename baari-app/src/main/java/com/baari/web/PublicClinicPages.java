package com.baari.web;

import com.baari.clinic.PublicClinic;
import com.baari.clinic.QueueDirectory;
import com.baari.common.NotFoundException;
import java.util.Locale;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

/**
 * The clinic's public page (ADR 0027): which doctor sees which problem, when they are in, and a way
 * into their queue. No login and, like the other patient pages, no session.
 */
@Controller
class PublicClinicPages {

    private final QueueDirectory directory;
    private final DoctorCards cards;

    PublicClinicPages(QueueDirectory directory, DoctorCards cards) {
        this.directory = directory;
        this.cards = cards;
    }

    @GetMapping("/c/{clinicSlug}")
    String clinic(@PathVariable String clinicSlug, Locale locale, Model model) {
        PublicClinic clinic = directory.findClinic(clinicSlug).orElseThrow(() -> new NotFoundException("Clinic"));
        model.addAttribute("clinic", clinic.clinic());
        model.addAttribute("doctors", cards.of(clinic, locale));
        return "patient/clinic";
    }
}
