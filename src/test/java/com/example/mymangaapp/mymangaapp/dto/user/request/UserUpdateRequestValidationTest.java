package com.example.mymangaapp.mymangaapp.dto.user.request;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class UserUpdateRequestValidationTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    void acceptsValidFacebookDiscordUrlsAndPlainHandles() {
        var req = UserUpdateRequest.builder()
                .facebook("https://www.facebook.com/reader.demo")
                .discord("https://discord.gg/abc123")
                .build();
        assertThat(validator.validate(req)).isEmpty();

        var handles = UserUpdateRequest.builder()
                .facebook("reader_fb")
                .discord("reader#1234")
                .build();
        assertThat(validator.validate(handles)).isEmpty();

        var blank = UserUpdateRequest.builder().facebook("").discord("").build();
        assertThat(validator.validate(blank)).isEmpty();
    }

    @Test
    void rejectsPhishingAndJavascriptUrlsAndOversizedStrings() {
        var phishingFb = UserUpdateRequest.builder().facebook("https://evil-facebook.com/login").build();
        assertThat(validator.validate(phishingFb)).isNotEmpty();

        var userinfoSpoof = UserUpdateRequest.builder().facebook("https://facebook.com@evil.com/phish").build();
        assertThat(validator.validate(userinfoSpoof)).isNotEmpty();

        var phishingDiscord = UserUpdateRequest.builder().discord("https://phish.example/nitro").build();
        assertThat(validator.validate(phishingDiscord)).isNotEmpty();

        var jsScheme = UserUpdateRequest.builder().facebook("javascript:alert(1)").build();
        assertThat(validator.validate(jsScheme)).isNotEmpty();

        var tooLong = UserUpdateRequest.builder().facebook("a".repeat(256)).build();
        assertThat(validator.validate(tooLong)).isNotEmpty();
    }
}
