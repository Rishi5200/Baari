package com.baari.web;

import com.baari.clinic.OwnPasswordService;
import com.baari.clinic.StaffPrincipal;
import com.baari.clinic.WrongPasswordException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * "Change password" for every logged-in staff user, platform admin included (ADR 0016). The rules
 * (current password check, length, which account) live in {@link OwnPasswordService}; this class
 * only checks that the form is filled in and turns errors into messages.
 */
@Controller
@RequestMapping("/account/password")
class AccountPages {

    /** Same length rule as a reset by a clinic admin ({@code StaffPages.PasswordForm}). */
    record ChangePasswordForm(
            @NotBlank String currentPassword,
            @NotBlank @Size(min = 8, max = 72) String newPassword,
            String confirmPassword) {
        @Override
        public String toString() {
            return "ChangePasswordForm[***]";
        }
    }

    private final OwnPasswordService passwords;
    private final MessageSource messages;

    AccountPages(OwnPasswordService passwords, MessageSource messages) {
        this.passwords = passwords;
        this.messages = messages;
    }

    @GetMapping
    String form(StaffPrincipal caller) {
        return "account/password";
    }

    @PostMapping
    String change(
            StaffPrincipal caller,
            @Valid @ModelAttribute ChangePasswordForm form,
            BindingResult result,
            Locale locale,
            Model model,
            RedirectAttributes redirect) {
        Map<String, String> errors = new LinkedHashMap<>();
        if (result.hasFieldErrors("currentPassword")) {
            errors.put("currentPassword", text("account.password.currentRequired", locale));
        }
        if (result.hasFieldErrors("newPassword")) {
            errors.put("newPassword", text("account.password.length", locale));
        } else if (!form.newPassword().equals(form.confirmPassword())) {
            errors.put("confirmPassword", text("account.password.mismatch", locale));
        }
        if (errors.isEmpty()) {
            try {
                passwords.change(caller, form.currentPassword(), form.newPassword());
                redirect.addFlashAttribute("flash", text("account.password.changed", locale));
                return "redirect:/account/password";
            } catch (WrongPasswordException e) {
                errors.put("currentPassword", text("account.password.wrong", locale));
            }
        }
        model.addAttribute("errors", errors);
        return "account/password";
    }

    private String text(String key, Locale locale) {
        return messages.getMessage(key, null, locale);
    }
}
