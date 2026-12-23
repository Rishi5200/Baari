package com.baari.web;

import com.baari.common.QrCode;
import com.baari.eta.DisplayBoardView;
import com.baari.eta.EtaService;
import com.baari.queue.DisplayJoinLink;
import com.baari.queue.QueueQueryService;
import jakarta.servlet.http.HttpServletResponse;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

/**
 * The waiting-room TV (PLAN §2.2 screen 5). The display key in the URL is the only credential, so
 * the page is not cached and the key is never sent on as a referrer. It shows display codes only.
 */
@Controller
class DisplayPages {

    private static final MediaType SVG = MediaType.valueOf("image/svg+xml");

    private final QueueQueryService queries;
    private final EtaService eta;

    DisplayPages(QueueQueryService queries, EtaService eta) {
        this.eta = eta;
        this.queries = queries;
    }

    @GetMapping("/display/{queueId}")
    String display(@PathVariable UUID queueId, @RequestParam String key, HttpServletResponse response, Model model) {
        DisplayBoardView view = eta.displayBoard(queueId, key);
        model.addAttribute("board", view.board());
        model.addAttribute("typicalWait", view.typicalWait());
        model.addAttribute("doctorStartsAt", view.doctorStartsAt());
        model.addAttribute("queueId", queueId);
        model.addAttribute("key", key);
        model.addAttribute("joinLink", queries.displayJoinLink(queueId, key).orElse(null));
        model.addAttribute(
                "joinBase", ServletUriComponentsBuilder.fromCurrentContextPath().toUriString());
        response.setHeader("Referrer-Policy", "no-referrer");
        response.setHeader("Cache-Control", "no-store");
        return "display/board";
    }

    /** The TV's script fetches the next rotating join link from here before the current one expires. */
    @GetMapping("/api/display/queues/{queueId}/join-link")
    @ResponseBody
    ResponseEntity<DisplayJoinLink> joinLink(
            @PathVariable UUID queueId, @RequestParam String key, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        return ResponseEntity.of(queries.displayJoinLink(queueId, key));
    }

    /**
     * The rotating join link as a QR image (ADR 0017), always for the current window, so it encodes
     * the same link the page shows as text. Served from our own origin because the CSP allows no
     * outside images; the TV adds the window to the URL so each new code is a fresh request.
     */
    @GetMapping("/api/display/queues/{queueId}/join-qr.svg")
    @ResponseBody
    ResponseEntity<String> joinQr(@PathVariable UUID queueId, @RequestParam String key, HttpServletResponse response) {
        // set, not added: the security headers filter has already put a Referrer-Policy on the response
        response.setHeader("Referrer-Policy", "no-referrer");
        String base = ServletUriComponentsBuilder.fromCurrentContextPath().toUriString();
        return queries.displayJoinLink(queueId, key)
                .map(link -> ResponseEntity.ok()
                        .cacheControl(CacheControl.noStore())
                        .contentType(SVG)
                        .body(QrCode.encode(base + link.path()).toSvg()))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }
}
