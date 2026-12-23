package com.baari.eta;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * A queue as a patient sees it before joining (PLAN Appendix A). It is here and not with the other
 * public endpoints because it includes a wait estimate, and {@code queue} must not depend on
 * {@code eta}.
 */
@RestController
class PublicQueueInfoApi {

    private final EtaService eta;

    PublicQueueInfoApi(EtaService eta) {
        this.eta = eta;
    }

    @GetMapping("/api/public/queues/{clinicSlug}/{queueSlug}")
    JoinQueueView queue(@PathVariable String clinicSlug, @PathVariable String queueSlug) {
        return eta.joinQueueView(clinicSlug, queueSlug);
    }
}
