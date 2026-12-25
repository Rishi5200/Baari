package com.baari.web;

import com.baari.clinic.StaffPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

/** Landing page after login: today's queues, one click away from the console. */
@Controller
class HomeController {

    private final TodayQueues today;

    HomeController(TodayQueues today) {
        this.today = today;
    }

    /** {@code /staff/queues} is the older address of the same list; bookmarks keep working. */
    @GetMapping({"/", "/staff/queues"})
    String home(StaffPrincipal caller, Model model) {
        if (caller.clinicId() != null) { // the platform admin has no clinic and so no queues
            model.addAttribute("queues", today.of(caller));
        }
        return "home";
    }
}
