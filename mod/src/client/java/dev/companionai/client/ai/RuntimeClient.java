package dev.companionai.client.ai;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;

/**
 * Talks to the local Companion Runtime over loopback HTTP. Frames and prompts
 * never leave the machine. Always async: the render/client thread must never
 * block on the model (cold loads can take tens of seconds).
 */
public final class RuntimeClient {
	/** Literal 127.0.0.1: "localhost" can resolve to ::1 on Windows and stall. */
	public static final String DEFAULT_BASE_URL = "http://127.0.0.1:8765";

	// HTTP/1.1 forced: the default client attempts an h2c upgrade on plain http,
	// which uvicorn mishandles - the request arrives with an empty body (422).
	private static final HttpClient HTTP = HttpClient.newBuilder()
			.version(HttpClient.Version.HTTP_1_1)
			.connectTimeout(Duration.ofSeconds(3))
			.build();

	public static String baseUrl() {
		return System.getProperty("companionai.runtime.url", DEFAULT_BASE_URL);
	}

	public static CompletableFuture<HttpResponse<String>> decide(String observationJson) {
		HttpRequest request = HttpRequest.newBuilder()
				.uri(URI.create(baseUrl() + "/v1/decide"))
				.timeout(Duration.ofSeconds(90))
				.header("Content-Type", "application/json")
				.POST(HttpRequest.BodyPublishers.ofString(observationJson))
				.build();
		return HTTP.sendAsync(request, HttpResponse.BodyHandlers.ofString());
	}

	public static CompletableFuture<HttpResponse<String>> health() {
		HttpRequest request = HttpRequest.newBuilder()
				.uri(URI.create(baseUrl() + "/health"))
				.timeout(Duration.ofSeconds(4))
				.GET()
				.build();
		return HTTP.sendAsync(request, HttpResponse.BodyHandlers.ofString());
	}

	public static CompletableFuture<HttpResponse<String>> summarizeMemory(String agentId) {
		HttpRequest request = HttpRequest.newBuilder()
				.uri(URI.create(baseUrl() + "/v1/summarize-memory"))
				.timeout(Duration.ofSeconds(30))
				.header("Content-Type", "application/json")
				.POST(HttpRequest.BodyPublishers.ofString("{\"agent_id\": \"" + agentId + "\"}"))
				.build();
		return HTTP.sendAsync(request, HttpResponse.BodyHandlers.ofString());
	}

	private RuntimeClient() {
	}
}
