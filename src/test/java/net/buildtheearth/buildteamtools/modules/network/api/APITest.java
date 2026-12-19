package net.buildtheearth.buildteamtools.modules.network.api;

import com.sun.net.httpserver.HttpServer;
import okhttp3.MediaType;
import okhttp3.RequestBody;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class APITest {
    private static HttpServer server;
    private static String baseUrl;

    @BeforeAll
    static void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            if (path.equals("/broken-body")) {
                exchange.sendResponseHeaders(502, 100);
                exchange.getResponseBody().write("partial".getBytes(StandardCharsets.UTF_8));
                exchange.getResponseBody().flush();
                exchange.close();
                return;
            }

            int status;
            String body;
            switch (path) {
                case "/json-error" -> {
                    status = 502;
                    body = "{\"message\":\"upstream unavailable\"}";
                }
                case "/text-error" -> {
                    status = 400;
                    body = "invalid warp";
                }
                case "/empty-error" -> {
                    status = 503;
                    body = "";
                }
                default -> {
                    status = 200;
                    body = "ok";
                }
            }

            byte[] response = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, response.length == 0 ? -1 : response.length);
            if (response.length > 0) {
                exchange.getResponseBody().write(response);
            }
            exchange.close();
        });
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterAll
    static void stopServer() {
        server.stop(0);
    }

    @Test
    void allAsyncMethodsIncludeJsonServerErrorResponse() throws Exception {
        for (String method : new String[]{"GET", "POST", "PUT", "DELETE"}) {
            IOException error = awaitFailure(method, "/json-error");

            assertTrue(error.getMessage().contains("HTTP 502 Bad Gateway"), method + ": " + error.getMessage());
            assertTrue(error.getMessage().contains("upstream unavailable"), method + ": " + error.getMessage());
        }
    }

    @Test
    void includesTextResponseBody() throws Exception {
        IOException error = awaitFailure("GET", "/text-error");

        assertTrue(error.getMessage().contains("HTTP 400 Bad Request"));
        assertTrue(error.getMessage().contains("invalid warp"));
    }

    @Test
    void reportsStatusWhenErrorResponseBodyIsEmpty() throws Exception {
        IOException error = awaitFailure("GET", "/empty-error");

        assertTrue(error.getMessage().contains("HTTP 503 Service Unavailable"));
        assertTrue(error.getMessage().contains("empty response body"));
    }

    @Test
    void preservesStatusWhenErrorResponseBodyCannotBeRead() throws Exception {
        IOException error = awaitFailure("GET", "/broken-body");

        assertTrue(error.getMessage().contains("HTTP 502 Bad Gateway"), error.getMessage());
        assertTrue(error.getMessage().contains("could not read response body"), error.getMessage());
        assertTrue(error.getCause() instanceof IOException);
    }

    @Test
    void returnsSuccessfulResponseBody() throws Exception {
        for (String method : new String[]{"GET", "POST", "PUT", "DELETE"}) {
            assertEquals("ok", request(method, "/success").get(3, TimeUnit.SECONDS));
        }
    }

    @Test
    void synchronousMethodsIncludeStatusAndResponseBody() {
        for (String method : new String[]{"GET", "POST", "PUT", "DELETE"}) {
            IOException error = assertThrows(IOException.class, () -> syncRequest(method, "/text-error"));

            assertTrue(error.getMessage().contains("HTTP 400 Bad Request"));
            assertTrue(error.getMessage().contains("invalid warp"));
        }
    }

    @Test
    void reportsNetworkFailuresThroughFailureCallback() throws Exception {
        IOException error = awaitFailure("GET", "http://127.0.0.1:1/unreachable");

        assertTrue(error.getMessage() != null && !error.getMessage().isBlank());
    }

    private CompletableFuture<String> request(String method, String path) {
        CompletableFuture<String> result = new CompletableFuture<>();
        API.ApiResponseCallback callback = new API.ApiResponseCallback() {
            @Override
            public void onResponse(String response) {
                result.complete(response);
            }

            @Override
            public void onFailure(IOException error) {
                result.completeExceptionally(error);
            }
        };

        String url = path.startsWith("http") ? path : baseUrl + path;
        RequestBody requestBody = RequestBody.create("{}", MediaType.parse("application/json"));
        switch (method) {
            case "GET" -> API.getAsync(url, callback);
            case "POST" -> API.postAsync(url, requestBody, callback);
            case "PUT" -> API.putAsync(url, requestBody, callback);
            case "DELETE" -> API.deleteAsync(url, requestBody, callback);
            default -> throw new IllegalArgumentException("Unsupported method: " + method);
        }
        return result;
    }

    private String syncRequest(String method, String path) throws IOException {
        String url = baseUrl + path;
        RequestBody requestBody = RequestBody.create("{}", MediaType.parse("application/json"));
        return switch (method) {
            case "GET" -> API.get(url);
            case "POST" -> API.post(url, requestBody);
            case "PUT" -> API.put(url, requestBody);
            case "DELETE" -> API.delete(url, requestBody);
            default -> throw new IllegalArgumentException("Unsupported method: " + method);
        };
    }

    private IOException awaitFailure(String method, String path) throws Exception {
        try {
            request(method, path).get(3, TimeUnit.SECONDS);
            throw new AssertionError("Expected the API request to fail");
        } catch (ExecutionException e) {
            assertTrue(e.getCause() instanceof IOException);
            return (IOException) e.getCause();
        }
    }
}