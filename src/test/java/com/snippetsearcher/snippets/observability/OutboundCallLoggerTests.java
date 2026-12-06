package com.snippetsearcher.snippets.observability;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.IOException;
import java.net.URI;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.MDC;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpMethod;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.http.client.MockClientHttpResponse;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

// Cada llamada a otro servicio queda en el log, sin la query ni los headers.
@ExtendWith(OutputCaptureExtension.class)
class OutboundCallLoggerTests {

    @Test
    void logsWhoWasCalledWhatItAnsweredAndHowLongItTook(CapturedOutput output) {
        var builder = RestClient.builder().requestInterceptor(new OutboundCallLogger());
        var server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("http://permission-service/permissions/snippets?relation=all"))
                .andRespond(withSuccess());
        server.expect(requestTo("http://asset-service/v1/asset/snippets/1"))
                .andRespond(withServerError());
        var client = builder.build();

        client.get()
                .uri("http://permission-service/permissions/snippets?relation=all")
                .header("Authorization", "Bearer secreto")
                .retrieve()
                .toBodilessEntity();
        try {
            client.get()
                    .uri("http://asset-service/v1/asset/snippets/1")
                    .retrieve()
                    .toBodilessEntity();
        } catch (RuntimeException expected) {
            // 500: el log lo registra igual.
        }

        assertThat(output).contains("llamada GET permission-service/permissions/snippets → 200 en");
        assertThat(output).contains("llamada GET asset-service/v1/asset/snippets/1 → 500 en");
        assertThat(output).doesNotContain("relation=all").doesNotContain("secreto");
    }

    // Si la llamada ni siquiera llega (se corta la conexión), también queda en
    // el log, y el error sigue hacia quien llamó.
    @Test
    void logsACallThatFailed(CapturedOutput output) {
        var request =
                new MockClientHttpRequest(
                        HttpMethod.GET, URI.create("http://printscript-service/lint"));

        assertThatThrownBy(
                        () ->
                                new OutboundCallLogger()
                                        .intercept(
                                                request,
                                                new byte[0],
                                                (sent, body) -> {
                                                    throw new IOException("se cortó la conexión");
                                                }))
                .isInstanceOf(IOException.class);

        assertThat(output)
                .contains("llamada GET printscript-service/lint → falló en")
                .contains("se cortó la conexión");
    }

    // Si el pedido ya trae un requestId, no se cambia.
    @Test
    void keepsARequestIdThatIsAlreadyThere() throws IOException {
        var request =
                new MockClientHttpRequest(
                        HttpMethod.GET, URI.create("http://permission-service/permissions"));
        request.getHeaders().set(RequestContextFilter.REQUEST_ID_HEADER, "del-synthetic");
        MDC.put(LogContext.REQUEST_ID, "pedido-1");
        try {
            new OutboundCallLogger()
                    .intercept(request, new byte[0], (sent, body) -> new MockClientHttpResponse());
        } finally {
            MDC.remove(LogContext.REQUEST_ID);
        }

        assertThat(request.getHeaders().getFirst(RequestContextFilter.REQUEST_ID_HEADER))
                .isEqualTo("del-synthetic");
    }

    // El servicio llamado recibe el requestId del pedido, para sus logs.
    @Test
    void passesTheRequestIdOfTheRequest() {
        var builder = RestClient.builder().requestInterceptor(new OutboundCallLogger());
        var server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("http://permission-service/permissions/snippets"))
                .andExpect(header(RequestContextFilter.REQUEST_ID_HEADER, "pedido-1"))
                .andRespond(withSuccess());
        MDC.put(LogContext.REQUEST_ID, "pedido-1");
        try {
            builder.build()
                    .get()
                    .uri("http://permission-service/permissions/snippets")
                    .retrieve()
                    .toBodilessEntity();
        } finally {
            MDC.remove(LogContext.REQUEST_ID);
        }
        server.verify();
    }
}
