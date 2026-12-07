package com.example.mymangaapp.mymangaapp.security.utils;

import com.example.mymangaapp.mymangaapp.entity.User;
import com.example.mymangaapp.mymangaapp.service.InvalidatedTokenService;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class JwtUtilsTest {

    @Test
    void verifiesSignatureBeforeConsultingRevocationStore() {
        var revocations = mock(InvalidatedTokenService.class);
        var verifier = jwt(revocations, "a");
        var user = User.builder().id("user-1").build();

        String untrusted = jwt(revocations, "b").generateAccessToken(user);
        assertThat(verifier.verifiedClaims(untrusted)).isNull();
        verifyNoInteractions(revocations);

        String token = verifier.generateAccessToken(user);
        assertThat(verifier.verifiedClaims(token).getSubject()).isEqualTo(user.getId());
        when(revocations.isTokenInvalidated(anyString())).thenReturn(true);
        assertThat(verifier.verifiedClaims(token)).isNull();
    }

    private JwtUtils jwt(InvalidatedTokenService revocations, String keyCharacter) {
        var jwt = new JwtUtils(revocations);
        ReflectionTestUtils.setField(jwt, "signerKey", keyCharacter.repeat(64));
        ReflectionTestUtils.setField(jwt, "accessTtl", Duration.ofMinutes(15));
        return jwt;
    }
}
