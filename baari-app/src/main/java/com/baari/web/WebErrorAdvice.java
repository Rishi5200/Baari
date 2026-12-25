package com.baari.web;

import com.baari.common.DomainException;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.ConstraintViolationException;
import java.util.Locale;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;

/**
 * Turns domain errors from the HTML pages into the {@code error} page with the right status.
 * Ordered before {@code ProblemDetailAdvice} (which answers JSON for the REST APIs) and limited to
 * this package, so browsers get a page and API clients still get RFC 9457 bodies.
 */
@ControllerAdvice(basePackages = "com.baari.web")
@Order(Ordered.HIGHEST_PRECEDENCE)
class WebErrorAdvice {

    private final ProblemText problemText;

    WebErrorAdvice(ProblemText problemText) {
        this.problemText = problemText;
    }

    @ExceptionHandler(DomainException.class)
    String handleDomain(DomainException ex, Locale locale, HttpServletResponse response, Model model) {
        return errorPage(ex.status(), problemText.of(ex, locale), response, model);
    }

    /** Service-level Bean Validation that the form validation didn't catch first. */
    @ExceptionHandler(ConstraintViolationException.class)
    String handleValidation(HttpServletResponse response, Model model) {
        return errorPage(HttpStatus.BAD_REQUEST, "Some of the values you entered are not valid.", response, model);
    }

    /** Two people saved the same doctor, queue or staff login at the same moment. */
    @ExceptionHandler(OptimisticLockingFailureException.class)
    String handleOptimisticLock(HttpServletResponse response, Model model) {
        return errorPage(
                HttpStatus.CONFLICT,
                "Someone else changed this at the same time. Go back, reload the page and try again.",
                response,
                model);
    }

    private static String errorPage(HttpStatus status, String message, HttpServletResponse response, Model model) {
        response.setStatus(status.value());
        model.addAttribute("status", status.value());
        model.addAttribute("error", status.getReasonPhrase());
        model.addAttribute("message", message);
        return "error";
    }
}
