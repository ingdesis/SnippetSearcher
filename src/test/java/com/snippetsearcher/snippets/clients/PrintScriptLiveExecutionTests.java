package com.snippetsearcher.snippets.clients;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.snippetsearcher.snippets.clients.Diagnostic.Position;
import com.snippetsearcher.snippets.clients.Diagnostic.Range;
import com.snippetsearcher.snippets.clients.Language.LiveListener;
import com.snippetsearcher.snippets.observability.LogContext;
import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.MDC;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.WebSocketMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.client.WebSocketClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

// Prueba la ejecución en vivo contra un WebSocket de PrintScript simulado: qué
// mensajes manda y cómo traduce los que recibe.
class PrintScriptLiveExecutionTests {

    private static final URI URI_EXECUTE = URI.create("ws://printscript-service/execute");

    private final JsonMapper json = JsonMapper.builder().build();
    private final List<String> sent = new ArrayList<>();

    private WebSocketClient client;
    private WebSocketSession session;
    private RecordingListener listener;

    @BeforeEach
    void setUp() throws IOException {
        client = mock(WebSocketClient.class);
        session = mock(WebSocketSession.class);
        listener = new RecordingListener();
        when(session.isOpen()).thenReturn(true);
        when(session.getId()).thenReturn("1");
        doAnswer(
                        call -> {
                            WebSocketMessage<?> message = call.getArgument(0);
                            sent.add((String) message.getPayload());
                            return null;
                        })
                .when(session)
                .sendMessage(any());
        when(client.execute(
                        any(WebSocketHandler.class),
                        any(WebSocketHttpHeaders.class),
                        eq(URI_EXECUTE)))
                .thenReturn(CompletableFuture.completedFuture(session));
    }

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void startsWithTheCodeTheVersionTheInputsAndTheRequestId() {
        MDC.put(LogContext.REQUEST_ID, "req-1");

        start(List.of("Ana"));

        var headers = ArgumentCaptor.forClass(WebSocketHttpHeaders.class);
        verify(client).execute(any(WebSocketHandler.class), headers.capture(), eq(URI_EXECUTE));
        assertThat(headers.getValue().getFirst("X-Request-Id")).isEqualTo("req-1");
        var startMessage = read(sent.getFirst());
        assertThat(startMessage.get("type").asString()).isEqualTo("start");
        assertThat(startMessage.get("code").asString()).isEqualTo("println(1);");
        assertThat(startMessage.get("version").asString()).isEqualTo("1.1");
        assertThat(startMessage.get("inputs").get(0).asString()).isEqualTo("Ana");
    }

    @Test
    void withoutInputsNorRequestIdTheStartDoesNotCarryThem() {
        start(null);

        var headers = ArgumentCaptor.forClass(WebSocketHttpHeaders.class);
        verify(client).execute(any(WebSocketHandler.class), headers.capture(), eq(URI_EXECUTE));
        assertThat(headers.getValue().containsHeader("X-Request-Id")).isFalse();
        assertThat(read(sent.getFirst()).has("inputs")).isFalse();
    }

    @Test
    void ifPrintScriptDoesNotAnswerItFails() {
        when(client.execute(
                        any(WebSocketHandler.class),
                        any(WebSocketHttpHeaders.class),
                        eq(URI_EXECUTE)))
                .thenReturn(CompletableFuture.failedFuture(new IOException("conexión rechazada")));

        assertThatThrownBy(() -> start(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("PrintScript");
    }

    @Test
    void ifTheThreadIsInterruptedWhileConnectingItFailsAndKeepsTheInterruption() {
        when(client.execute(
                        any(WebSocketHandler.class),
                        any(WebSocketHttpHeaders.class),
                        eq(URI_EXECUTE)))
                .thenReturn(new CompletableFuture<>());
        Thread.currentThread().interrupt();

        try {
            assertThatThrownBy(() -> start(null)).isInstanceOf(IllegalStateException.class);
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void sendsTheInputs() {
        var execution = start(null);

        execution.input("Leo");

        var input = read(sent.get(1));
        assertThat(input.get("type").asString()).isEqualTo("input");
        assertThat(input.get("value").asString()).isEqualTo("Leo");
    }

    @Test
    void translatesTheMessagesOfPrintScript() {
        var execution = start(null);

        execution.handleTextMessage(
                session, text("{\"type\": \"input-request\", \"prompt\": \"Nombre:\"}"));
        execution.handleTextMessage(
                session, text("{\"type\": \"output\", \"value\": \"Hola Leo\"}"));
        execution.handleTextMessage(
                session,
                text(
                        """
                                {"type": "error", "diagnostic": {"rule": "INPUT_UNAVAILABLE", "message": "No input",
                                  "range": {"start": {"line": 2, "column": 1}, "end": {"line": 2, "column": 9}}}}
                                """));
        execution.handleTextMessage(session, text("{\"type\": \"end\"}"));
        execution.afterConnectionClosed(session, CloseStatus.NORMAL);

        assertThat(listener.events)
                .containsExactly(
                        "input-request Nombre:",
                        "output Hola Leo",
                        "error INPUT_UNAVAILABLE",
                        "end");
        assertThat(listener.diagnostic)
                .isEqualTo(
                        new Diagnostic(
                                "INPUT_UNAVAILABLE",
                                "No input",
                                new Range(new Position(2, 1), new Position(2, 9))));
    }

    @Test
    void ignoresMessagesThatAreNotJsonOrUnknown() {
        var execution = start(null);

        execution.handleTextMessage(session, text("esto no es JSON"));
        execution.handleTextMessage(session, text("{\"type\": \"otra-cosa\"}"));

        assertThat(listener.events).isEmpty();
    }

    @Test
    void ifPrintScriptClosesBeforeTheEndItIsAFailure() {
        var execution = start(null);

        execution.afterConnectionClosed(session, CloseStatus.SERVER_ERROR);

        assertThat(listener.events)
                .containsExactly("failure PrintScript cerró la ejecución sin terminarla (1011)");
    }

    @Test
    void stopClosesTheConnection() throws IOException {
        var execution = start(null);

        execution.stop();

        verify(session).close(CloseStatus.NORMAL);
    }

    @Test
    void stopDoesNothingIfTheConnectionIsAlreadyClosed() throws IOException {
        var execution = start(null);
        when(session.isOpen()).thenReturn(false);

        execution.stop();
        execution.input("no llega");

        verify(session, never()).close(any());
        assertThat(sent).hasSize(1);
    }

    @Test
    void anErrorWhileClosingIsOnlyLogged() throws IOException {
        var execution = start(null);
        doThrow(new IOException("ya cerrada")).when(session).close(any());

        execution.stop();

        verify(session).close(CloseStatus.NORMAL);
    }

    @Test
    void ifAMessageCannotBeSentTheExecutionStops() throws IOException {
        var execution = start(null);
        doThrow(new IOException("se cortó")).when(session).sendMessage(any());

        execution.input("Leo");

        verify(session).close(CloseStatus.NORMAL);
    }

    private PrintScriptLiveExecution start(List<String> inputs) {
        return PrintScriptLiveExecution.start(
                client, URI_EXECUTE, json, "println(1);", "1.1", inputs, listener);
    }

    private JsonNode read(String message) {
        return json.readTree(message);
    }

    private static TextMessage text(String payload) {
        return new TextMessage(payload);
    }

    private static final class RecordingListener implements LiveListener {

        private final List<String> events = new ArrayList<>();
        private Diagnostic diagnostic;

        @Override
        public void output(String value) {
            events.add("output " + value);
        }

        @Override
        public void inputRequest(String prompt) {
            events.add("input-request " + prompt);
        }

        @Override
        public void error(Diagnostic received) {
            diagnostic = received;
            events.add("error " + received.rule());
        }

        @Override
        public void end() {
            events.add("end");
        }

        @Override
        public void failure(String reason) {
            events.add("failure " + reason);
        }
    }
}
