package io.cartogra.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * The keep-alive time of the gateway is not the socket read timeout (ADR-0035).
 * The read timeout is 1 s here, so an idle connection must stay open after 3 s.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "server.tomcat.connection-timeout=1s")
class KeepAliveIT extends AbstractGatewayIT {

    private static final byte[] HEALTH_REQUEST =
        "GET /actuator/health HTTP/1.1\r\nHost: localhost\r\n\r\n".getBytes(StandardCharsets.US_ASCII);

    @LocalServerPort
    private int port;

    @Test
    void idleConnectionStaysOpenAfterTheReadTimeout() throws Exception {
        try (Socket socket = new Socket("localhost", port)) {
            socket.setSoTimeout(1000);
            socket.getOutputStream().write(HEALTH_REQUEST);
            String first = readAvailable(socket.getInputStream());
            assertThat(first).startsWith("HTTP/1.1 200").doesNotContainIgnoringCase("Connection: close");

            Thread.sleep(3000);

            socket.getOutputStream().write(HEALTH_REQUEST);
            assertThat(readAvailable(socket.getInputStream())).startsWith("HTTP/1.1 200");
        }
    }

    /** Reads until the server sends no more bytes for the socket timeout, or closes the connection. */
    private static String readAvailable(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        try {
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
        } catch (SocketTimeoutException e) {
            // No more bytes: the response is complete and the connection is still open.
        }
        return out.toString(StandardCharsets.US_ASCII);
    }
}
