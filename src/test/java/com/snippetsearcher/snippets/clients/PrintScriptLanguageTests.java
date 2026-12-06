package com.snippetsearcher.snippets.clients;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.snippetsearcher.snippets.clients.Diagnostic.Position;
import com.snippetsearcher.snippets.clients.Diagnostic.Range;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

// Prueba el cliente contra un servicio de PrintScript simulado: qué pedido
// arma y cómo lee los diagnósticos.
class PrintScriptLanguageTests {

    private MockRestServiceServer server;
    private PrintScriptLanguage language;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        language =
                new PrintScriptLanguage(
                        builder, "http://printscript-service", JsonMapper.builder().build());
    }

    @Test
    void sendsTheCodeAndVersionAndReadsTheDiagnostics() {
        server.expect(requestTo("http://printscript-service/validate"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().json("{\"code\": \"println(1)\", \"version\": \"1.1\"}"))
                .andRespond(
                        withSuccess(
                                """
                                        {"diagnostics": [{"rule": "MISSING_SEMICOLON", "message": "Expected ';'",
                                          "range": {"start": {"line": 1, "column": 11}, "end": {"line": 1, "column": 11}}}]}
                                        """,
                                MediaType.APPLICATION_JSON));

        var diagnostics = language.validate("println(1)", "1.1");

        assertThat(diagnostics)
                .containsExactly(
                        new Diagnostic(
                                "MISSING_SEMICOLON",
                                "Expected ';'",
                                new Range(new Position(1, 11), new Position(1, 11))));
        server.verify();
    }

    @Test
    void evaluatesWithTheInputsAndReadsTheOutputs() {
        server.expect(requestTo("http://printscript-service/evaluate"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(
                        content()
                                .json(
                                        "{\"code\": \"x\", \"version\": \"1.1\", \"inputs\": [\"Ana\"]}"))
                .andRespond(
                        withSuccess(
                                "{\"outputs\": [\"Hola Ana\"], \"diagnostics\": []}",
                                MediaType.APPLICATION_JSON));

        var evaluation = language.evaluate("x", "1.1", List.of("Ana"));

        assertThat(evaluation.outputs()).containsExactly("Hola Ana");
        assertThat(evaluation.failed()).isFalse();
        server.verify();
    }

    @Test
    void anErrorWhileEvaluatingComesInTheDiagnostics() {
        server.expect(requestTo("http://printscript-service/evaluate"))
                .andRespond(
                        withSuccess(
                                """
                                        {"outputs": ["antes"], "diagnostics": [{"rule": "INPUT_UNAVAILABLE", "message": "No input",
                                          "range": {"start": {"line": 2, "column": 1}, "end": {"line": 2, "column": 9}}}]}
                                        """,
                                MediaType.APPLICATION_JSON));

        var evaluation = language.evaluate("x", "1.1", List.of());

        assertThat(evaluation.outputs()).containsExactly("antes");
        assertThat(evaluation.failed()).isTrue();
    }

    @Test
    void readsTheRuleCatalog() {
        server.expect(requestTo("http://printscript-service/rules"))
                .andRespond(
                        withSuccess(
                                """
                                        {"lint": [{"name": "identifier_format", "type": "text", "options": ["camel case", "snake case"],
                                                   "default": {"isActive": true, "value": "camel case"}}],
                                         "format": [{"name": "if-brace-same-line", "type": "boolean", "opposite": "if-brace-below-line",
                                                     "default": {"isActive": true, "value": null}}]}
                                        """,
                                MediaType.APPLICATION_JSON));

        var catalog = language.rules();

        assertThat(catalog.lint().getFirst().options()).containsExactly("camel case", "snake case");
        assertThat(catalog.lint().getFirst().defaultValue().value()).isEqualTo("camel case");
        assertThat(catalog.format().getFirst().opposite()).isEqualTo("if-brace-below-line");
    }

    @Test
    void lintsAndFormatsWithTheActiveRules() {
        server.expect(requestTo("http://printscript-service/lint"))
                .andExpect(
                        content()
                                .json(
                                        """
                                                {"code": "x", "version": "1.1", "rules": {"identifier_format": "camel case"}}
                                                """))
                .andRespond(
                        withSuccess(
                                """
                                        {"diagnostics": [{"rule": "identifier_format", "message": "m",
                                          "range": {"start": {"line": 1, "column": 5}, "end": {"line": 1, "column": 9}}}]}
                                        """,
                                MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://printscript-service/format"))
                .andRespond(
                        withSuccess(
                                "{\"content\": \"y\", \"diagnostics\": []}",
                                MediaType.APPLICATION_JSON));

        assertThat(language.lint("x", "1.1", java.util.Map.of("identifier_format", "camel case")))
                .extracting(Diagnostic::rule)
                .containsExactly("identifier_format");
        var formatted = language.format("x", "1.1", java.util.Map.of());
        assertThat(formatted.content()).isEqualTo("y");
        assertThat(formatted.failed()).isFalse();
        server.verify();
    }

    @Test
    void readsTheLibraryVersion() {
        server.expect(requestTo("http://printscript-service/version"))
                .andRespond(withSuccess("{\"library\": \"0.3.1\"}", MediaType.APPLICATION_JSON));

        assertThat(language.libraryVersion()).isEqualTo("0.3.1");
    }

    @Test
    void anEmptyAnswerGivesEmptyResults() {
        server.expect(requestTo("http://printscript-service/version")).andRespond(withSuccess());
        server.expect(requestTo("http://printscript-service/validate")).andRespond(withSuccess());
        server.expect(requestTo("http://printscript-service/evaluate")).andRespond(withSuccess());
        server.expect(requestTo("http://printscript-service/rules")).andRespond(withSuccess());
        server.expect(requestTo("http://printscript-service/lint")).andRespond(withSuccess());
        server.expect(requestTo("http://printscript-service/format")).andRespond(withSuccess());

        assertThat(language.libraryVersion()).isNull();
        assertThat(language.validate("x", "1.1")).isEmpty();
        assertThat(language.evaluate("x", "1.1", List.of()).outputs()).isEmpty();
        assertThat(language.rules().lint()).isEmpty();
        assertThat(language.lint("x", "1.1", java.util.Map.of())).isEmpty();
        var formatted = language.format("x", "1.1", java.util.Map.of());
        assertThat(formatted.content()).isEqualTo("x");
        assertThat(formatted.failed()).isFalse();
        server.verify();
    }

    @Test
    void missingListsInTheAnswerAreEmpty() {
        server.expect(requestTo("http://printscript-service/evaluate"))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://printscript-service/lint"))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://printscript-service/format"))
                .andRespond(withSuccess("{\"content\": \"y\"}", MediaType.APPLICATION_JSON));

        var evaluation = language.evaluate("x", "1.1", List.of());
        assertThat(evaluation.outputs()).isEmpty();
        assertThat(evaluation.failed()).isFalse();
        assertThat(language.lint("x", "1.1", java.util.Map.of())).isEmpty();
        assertThat(language.format("x", "1.1", java.util.Map.of()).failed()).isFalse();
        server.verify();
    }

    @Test
    void validCodeHasNoDiagnostics() {
        server.expect(requestTo("http://printscript-service/validate"))
                .andRespond(withSuccess("{\"diagnostics\": []}", MediaType.APPLICATION_JSON));

        assertThat(language.validate("println(1);", "1.1")).isEmpty();
    }
}
