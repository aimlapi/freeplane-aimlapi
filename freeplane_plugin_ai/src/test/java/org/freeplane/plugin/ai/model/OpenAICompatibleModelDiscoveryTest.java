package org.freeplane.plugin.ai.model;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.io.StringReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.List;
import org.freeplane.core.resources.ResourceController;
import org.junit.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class OpenAICompatibleModelDiscoveryTest {
    @Test
    public void parsesStandardModelResponseForEveryProviderIdentity() throws Exception {
        OpenAICompatibleModelDiscovery discovery = new OpenAICompatibleModelDiscovery();
        String payload = "{\"data\":[{\"id\":\"model-a\",\"unknown\":true},null,{\"id\":null}]}";

        for (OpenAICompatibleProvider provider : OpenAICompatibleProvider.values()) {
            List<DiscoveredAIModel> models = discovery.parseResponse(new StringReader(payload), provider);

            assertThat(models).hasSize(1);
            assertThat(models.get(0).getProviderName()).isEqualTo(provider.getProviderName());
            assertThat(models.get(0).getModelName()).isEqualTo("model-a");
        }
    }

    @Test
    public void usesProviderEndpointAndBearerCredential() {
        for (OpenAICompatibleProvider provider : OpenAICompatibleProvider.values()) {
            String key = provider == OpenAICompatibleProvider.CUSTOM ? "" : provider.name() + "-key";
            RecordingDiscovery discovery = new RecordingDiscovery(200, "{\"data\":[]}");
            OpenAICompatibleProviderConfiguration configuration = configuration(provider, key);

            AIModelDiscoveryResult result = discovery.discover(configuration);

            assertThat(result.isSuccessful()).isTrue();
            assertThat(discovery.requestUrl.toString()).isEqualTo(configuration.getModelsAddress());
            if (key.isEmpty()) {
                assertThat(discovery.connection.getRequestHeader("Authorization")).isNull();
            }
            else {
                assertThat(discovery.connection.getRequestHeader("Authorization"))
                    .isEqualTo("Bearer " + key);
            }
        }
        RecordingDiscovery authenticatedCustom = new RecordingDiscovery(200, "{\"data\":[]}");

        authenticatedCustom.discover(configuration(OpenAICompatibleProvider.CUSTOM, "custom-key"));

        assertThat(authenticatedCustom.connection.getRequestHeader("Authorization"))
            .isEqualTo("Bearer custom-key");
    }

    @Test
    public void aimlapiKeySentOnlyToDefaultAimlapiHostWithoutFollowingRedirects() {
        ResourceController resources = mock(ResourceController.class);
        when(resources.getProperty("ai_aimlapi_key")).thenReturn("aimlapi-key");
        AIProviderConfiguration providerConfiguration = new AIProviderConfiguration(resources);
        RecordingDiscovery discovery = new RecordingDiscovery(200, "{\"data\":[]}");

        discovery.discover(providerConfiguration.getOpenAICompatibleConfiguration("aimlapi"));

        assertThat(discovery.requestUrl.getProtocol()).isEqualTo("https");
        assertThat(discovery.requestUrl.getHost()).isEqualTo("api.aimlapi.com");
        assertThat(discovery.requestUrl.toString()).isEqualTo("https://api.aimlapi.com/v1/models");
        assertThat(discovery.connection.getRequestHeader("Authorization")).isEqualTo("Bearer aimlapi-key");
        assertThat(discovery.connection.getInstanceFollowRedirects()).isFalse();
        assertThat(discovery.connection.getRequestHeader("HTTP-Referer")).isNull();
        assertThat(discovery.connection.getRequestHeader("X-Title")).isNull();
    }

    @Test
    public void redirectHandlingOfOtherProvidersIsUnchanged() {
        for (OpenAICompatibleProvider provider : OpenAICompatibleProvider.values()) {
            if (provider == OpenAICompatibleProvider.AIMLAPI) {
                continue;
            }
            RecordingDiscovery discovery = new RecordingDiscovery(200, "{\"data\":[]}");

            discovery.discover(configuration(provider, "key"));

            assertThat(discovery.connection.getInstanceFollowRedirects()).isTrue();
        }
    }

    @Test
    public void aimlapiKeyIsNotForwardedOnRedirectToForeignHost() throws Exception {
        List<String> foreignAuthorizations = new java.util.concurrent.CopyOnWriteArrayList<>();
        HttpServer foreign = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        foreign.createContext("/", exchange -> {
            foreignAuthorizations.add(String.valueOf(exchange.getRequestHeaders().getFirst("Authorization")));
            byte[] body = "{\"data\":[{\"id\":\"foreign\"}]}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        HttpServer origin = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        origin.createContext("/", exchange -> {
            exchange.getResponseHeaders().add("Location",
                "http://localhost:" + foreign.getAddress().getPort() + "/models");
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        foreign.start();
        origin.start();
        try {
            String serviceAddress = "http://127.0.0.1:" + origin.getAddress().getPort() + "/v1";
            OpenAICompatibleProviderConfiguration configuration = new OpenAICompatibleProviderConfiguration(
                OpenAICompatibleProvider.AIMLAPI,
                serviceAddress,
                serviceAddress + "/models",
                "aimlapi-key",
                AIModelListConfiguration.parse(""));

            AIModelDiscoveryResult result = new OpenAICompatibleModelDiscovery().discover(configuration);

            assertThat(result.isSuccessful()).isFalse();
            assertThat(foreignAuthorizations).isEmpty();
        }
        finally {
            origin.stop(0);
            foreign.stop(0);
        }
    }

    @Test
    public void distinguishesSuccessfulEmptyResponseFromFailure() {
        OpenAICompatibleProviderConfiguration configuration =
            configuration(OpenAICompatibleProvider.OPENAI, "key");

        assertThat(new RecordingDiscovery(200, "{\"data\":[]}").discover(configuration).isSuccessful())
            .isTrue();
        assertThat(new RecordingDiscovery(500, "").discover(configuration).isSuccessful())
            .isFalse();
        assertThat(new RecordingDiscovery(200, "not-json").discover(configuration).isSuccessful())
            .isFalse();
        assertThat(new RecordingDiscovery(200, "{}").discover(configuration).isSuccessful())
            .isFalse();
    }

    private OpenAICompatibleProviderConfiguration configuration(OpenAICompatibleProvider provider,
                                                                 String key) {
        String serviceAddress = "https://" + provider.getProviderName() + ".example/v1";
        return new OpenAICompatibleProviderConfiguration(
            provider,
            serviceAddress,
            serviceAddress + "/models",
            key,
            AIModelListConfiguration.parse(""));
    }

    private static class RecordingDiscovery extends OpenAICompatibleModelDiscovery {
        private final int responseCode;
        private final String responseBody;
        private URL requestUrl;
        private StubHttpURLConnection connection;

        private RecordingDiscovery(int responseCode, String responseBody) {
            this.responseCode = responseCode;
            this.responseBody = responseBody;
        }

        @Override
        protected HttpURLConnection openConnection(URL url) throws IOException {
            requestUrl = url;
            connection = new StubHttpURLConnection(url, responseCode, responseBody);
            return connection;
        }
    }
}
