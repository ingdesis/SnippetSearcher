package com.snippetsearcher.snippets.language;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import com.snippetsearcher.snippets.clients.Language;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

// Qué lenguaje y qué versión se usan según lo que pide la UI.
class LanguageCatalogTests {

    private final Language printScript = mock(Language.class);

    private final MockEnvironment environment =
            new MockEnvironment()
                    .withProperty("languages.printscript.extension", "ps")
                    .withProperty("languages.printscript.versions", "1.0,1.1")
                    .withProperty("languages.printscript.default-version", "1.1")
                    .withProperty("languages.go.extension", "go")
                    .withProperty("languages.go.versions", "1.22")
                    .withProperty("languages.go.default-version", "1.22");

    // go está configurado pero no tiene implementación.
    private final LanguageCatalog catalog =
            new LanguageCatalog(environment, Map.of("printscript", printScript));

    @Test
    void withoutAVersionUsesTheDefaultOne() {
        assertThat(catalog.resolve("printscript", null).version()).isEqualTo("1.1");
        assertThat(catalog.resolve("printscript", " ").version()).isEqualTo("1.1");
        assertThat(catalog.resolve("printscript", "1.0").version()).isEqualTo("1.0");
        assertThat(catalog.resolve("printscript", "1.0").language()).isSameAs(printScript);
    }

    @Test
    void anUnknownLanguageOrVersionIsRejected() {
        assertThatThrownBy(() -> catalog.resolve("python", "3"))
                .isInstanceOf(UnsupportedLanguageException.class);
        assertThatThrownBy(() -> catalog.resolve("printscript", "2.0"))
                .isInstanceOf(UnsupportedLanguageException.class);
    }

    @Test
    void aConfiguredLanguageWithoutImplementationIsRejected() {
        assertThatThrownBy(() -> catalog.resolve("go", "1.22"))
                .isInstanceOf(UnsupportedLanguageException.class);
    }
}
