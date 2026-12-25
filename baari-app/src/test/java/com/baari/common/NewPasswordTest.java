package com.baari.common;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

@Tag("unit")
class NewPasswordTest {

    private final NewPassword.Validator rule = new NewPassword.Validator();

    private boolean accepts(String password) {
        return rule.isValid(password, null);
    }

    @Test
    void takesEightCharactersToSeventyTwoBytes() {
        assertThat(accepts("a".repeat(7))).isFalse();
        assertThat(accepts("a".repeat(8))).isTrue();
        assertThat(accepts("a".repeat(72))).isTrue();
        assertThat(accepts("a".repeat(73))).isFalse();
    }

    @Test
    void refusesNothingAndBlanks() {
        assertThat(accepts(null)).isFalse();
        assertThat(accepts(" ".repeat(10))).isFalse();
    }

    /** A Hindi letter is three bytes. */
    @Test
    void countsBytesBecauseBcryptDoes() {
        assertThat(accepts("क".repeat(24))).isTrue();
        assertThat(accepts("क".repeat(25))).isFalse();
    }

    @Test
    void whatItAcceptsCanBeHashed() {
        var bcrypt = new BCryptPasswordEncoder(4);
        String longest = "क".repeat(24);
        assertThat(bcrypt.matches(longest, bcrypt.encode(longest))).isTrue();
    }
}
