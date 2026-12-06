package com.snippetsearcher.snippets.snippet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

// Un resultado de una revisión vieja no pisa al de la última revisión pedida
// (ver Cola de mensajes en Decisiones técnicas).
class SnippetRevisionTests {

    private final Snippet snippet =
            new Snippet(
                    UUID.randomUUID(), "saludo", "", "printscript", "1.1", "clave", "auth0|ana");

    @Test
    void anOldLintResultIsDiscarded() {
        int old = snippet.requestLint();
        int latest = snippet.requestLint();

        assertThat(snippet.recordLint(old, List.of(), "0.3.0")).isFalse();
        assertThat(snippet.compliance()).isEqualTo(Compliance.PENDING);
        assertThat(snippet.recordLint(latest, List.of(), "0.3.1")).isTrue();
        assertThat(snippet.compliance()).isEqualTo(Compliance.COMPLIANT);
        assertThat(snippet.analyzedWith()).isEqualTo("0.3.1");
    }

    @Test
    void anOldLintFailureIsDiscarded() {
        int old = snippet.requestLint();
        int latest = snippet.requestLint();

        assertThat(snippet.lintFailed(old, "0.3.1")).isFalse();
        assertThat(snippet.compliance()).isEqualTo(Compliance.PENDING);
        assertThat(snippet.lintFailed(latest, "0.3.1")).isTrue();
        assertThat(snippet.compliance()).isEqualTo(Compliance.FAILED);
    }

    @Test
    void anOldFormattedVersionIsDiscarded() {
        int old = snippet.requestFormat();
        int latest = snippet.requestFormat();

        assertThat(snippet.recordFormatted(old, "vieja")).isFalse();
        assertThat(snippet.formattedKey()).isNull();
        assertThat(snippet.recordFormatted(latest, "nueva")).isTrue();
        assertThat(snippet.formattedKey()).isEqualTo("nueva");
    }

    @Test
    void anUnknownComplianceIsRejected() {
        assertThat(Compliance.fromValue("not-compliant")).isEqualTo(Compliance.NOT_COMPLIANT);
        assertThatThrownBy(() -> Compliance.fromValue("otra"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
