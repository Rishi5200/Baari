package com.baari.common.ratelimit;

import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Per-IP rate limits (PLAN §9.3, {@code baari.rate-limit}). Tests turn them off, because every test
 * request comes from the same address; {@code RateLimitIT} turns them back on.
 *
 * <p>Many patients share one address: everyone on the clinic's Wi-Fi, and thousands of phones behind
 * one address of a mobile network. So the patient limits only stop floods. A single person is held
 * back by the per-phone limit, and the size of a queue by {@code max-open-tokens}.
 */
@Validated
@ConfigurationProperties("baari.rate-limit")
record RateLimitProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("30") @Min(1) int joinPerMinute,
        @DefaultValue("600") @Min(1) int tokenPagePerMinute,
        @DefaultValue("600") @Min(1) int publicPagePerMinute,
        @DefaultValue("10") @Min(1) int loginPerMinute) {}
