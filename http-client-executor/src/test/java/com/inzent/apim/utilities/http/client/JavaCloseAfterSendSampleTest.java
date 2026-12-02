package com.inzent.apim.utilities.http.client;

import java.io.InputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.SSLContext;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.inzent.apim.utilities.http.client.config.ConnectionConfigure;
import com.inzent.apim.utilities.http.client.execution.ExecutionContext;
import com.inzent.apim.utilities.http.client.model.ConnectMethod;
import com.inzent.apim.utilities.http.client.model.ConnectorType;
import com.inzent.apim.utilities.http.client.model.RequestBody;

class JavaCloseAfterSendSampleTest {
	@TempDir
	Path directory;

	@ParameterizedTest
	@ValueSource(booleans = {false,
	                         true})
	void closesAfterFlushingTheRequest(boolean tls) throws Exception {
		byte[] payload = "hello".getBytes(StandardCharsets.US_ASCII);
		SSLContext sslContext = tls
		                        ? TlsFixture.localContext(this.directory)
		                        : null;
		try (ServerSocket server = tls
		                           ? sslContext.getServerSocketFactory()
		                                       .createServerSocket(0,
		                                                           1,
		                                                           InetAddress.getByName("127.0.0.1"))
		                           : new ServerSocket(0,
		                                              1,
		                                              InetAddress.getByName("127.0.0.1"))) {
			server.setSoTimeout(5000);
			CompletableFuture<Void> received = CompletableFuture.runAsync(() -> {
				try (Socket socket = server.accept()) {
					socket.setSoTimeout(5000);
					InputStream input = socket.getInputStream();
					Http1IntegrationTest.readHeaders(input);
					Assertions.assertArrayEquals(payload,
					                             input.readNBytes(payload.length));
					Assertions.assertEquals(-1,
					                        input.read());
				}
				catch (Exception exception) {
					throw new java.util.concurrent.CompletionException(exception);
				}
			});
			ConnectionConfigure.Builder settings = ConnectionConfigure.builder();
			if (tls) {
				settings.sslContext(sslContext);
			}
			try (HttpClientManager manager = HttpClientManager.create(settings.build());
			     HttpClientExecutor executor = manager.executorBuilder(ConnectorType.JAVA)
			                                          .build();
			     ExecutionContext context = ExecutionContext.builder(executor)
			                                                .url(URI.create((tls
			                                                                 ? "https"
			                                                                 : "http") + "://127.0.0.1:" + server.getLocalPort() + "/upload"))
			                                                .method(ConnectMethod.POST)
			                                                .body(RequestBody.bytes("text/plain",
			                                                                        payload))
			                                                .sendChunks(2,
			                                                            Duration.ofMillis(10))
			                                                .closeAfterSend(true)
			                                                .build()) {
				context.execute()
				       .throwIfFailed();
				Assertions.assertEquals(ExecutionContext.State.COMPLETED,
				                        context.state());
				Assertions.assertTrue(context.requestSent());
				Assertions.assertNull(context.response());
				received.get(5,
				             TimeUnit.SECONDS);
			}
		}
	}
}
