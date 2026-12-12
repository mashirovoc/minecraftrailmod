package msr3.railmod.gametest;

import msr3.railmod.RailMod;
import msr3.railmod.sim.Demo;
import msr3.railmod.track.DepotMarker;
import msr3.railmod.track.NetworkData;
import msr3.railmod.web.WebServer;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Attacks the running web server with what a stranger on the internet could send. */
public final class WebClientTest implements FabricClientGameTest {
	private static final Logger LOG = LoggerFactory.getLogger("railtest");

	private final HttpClient http = HttpClient.newHttpClient();
	private ClientGameTestContext context;
	private String base;
	private int failures;
	private int visitorNumber;

	@Override
	public void runTest(ClientGameTestContext context) {
		this.context = context;
		try (var world = context.worldBuilder().create()) {
			var server = world.getServer();
			server.runOnServer(s -> Demo.start(s.getPlayerList().getPlayers().get(0)));
			context.waitTicks(60);
			String[] codes = server.computeOnServer(s -> {
				var player = s.getPlayerList().getPlayers().get(0);
				String name = player.getGameProfile().getName();
				return new String[] {name, WebServer.AUTH.issue(player.getUUID(), name),
						WebServer.AUTH.issue(UUID.randomUUID(), "Guest")};
			});
			String depot = server.computeOnServer(s -> NetworkData.get(s.overworld()).network().markers().stream()
					.filter(DepotMarker.class::isInstance).findFirst().orElseThrow().id().toString());
			base = WebServer.url();

			expect("anonymous passenger map", 200, send(request("api/map")));
			expect("anonymous editor", 403, send(request("api/editor")));
			expect("anonymous model", 403, send(request("api/model?id=x")));
			expect("anonymous edit", 403, send(post("api/edit", "{\"op\":\"setRole\"}", null)));
			expect("without the request header", 403, send(request("api/edit")
					.POST(HttpRequest.BodyPublishers.ofString("{}"))));
			expect("foreign origin", 403, send(post("api/logout", "{}", null).header("Origin", "https://evil.test")));
			expect("file outside the web folder", 404, send(request("..%2Ffabric.mod.json")));
			expect("other method", 405, send(request("api/map").method("PUT", HttpRequest.BodyPublishers.noBody())));
			expect("broken JSON", 400, send(post("api/login", "{\"name\":", null)));
			expect("deeply nested JSON", 400, send(post("api/login", "[".repeat(30000), null)));
			expect("oversized body", 413, send(post("api/login", "x".repeat(70000), null)));
			check("foreign Host name (DNS rebinding)", raw("evil.test").startsWith("HTTP/1.1 403"));

			var headers = send(request("")).headers();
			check("security headers", headers.firstValue("Content-Security-Policy").orElse("").contains("default-src 'self'")
					&& headers.firstValue("X-Frame-Options").orElse("").equals("DENY")
					&& !headers.firstValue("Content-Security-Policy").orElse("").contains("unsafe"));

			String visitor = cookie(send(post("api/login", login("Guest", codes[2]), null)));
			expect("visitor editor", 403, send(request("api/editor").header("Cookie", visitor)));
			expect("visitor coupling", 403, send(post("api/edit", "{\"op\":\"coupleDeparture\",\"id\":\"" + depot + "\",\"departure\":\"" + depot
					+ "\",\"with\":\"" + depot + "\"}", visitor)));
			expect("visitor marker setting", 403, send(post("api/edit", "{\"op\":\"setMarker\",\"id\":\"" + depot + "\",\"kmh\":5}", visitor)));
			expect("visitor edit", 403, send(post("api/edit", "{\"op\":\"deleteMarker\",\"id\":\"" + depot + "\"}", visitor)));

			var response = send(post("api/login", login(codes[0], codes[1]), null));
			String admin = cookie(response);
			String set = response.headers().firstValue("Set-Cookie").orElse("");
			check("session cookie is HttpOnly and SameSite", set.contains("HttpOnly") && set.contains("SameSite=Strict"));
			expect("code cannot be used twice", 401, send(post("api/login", login(codes[0], codes[1]), null)));
			expect("admin editor", 200, send(request("api/editor").header("Cookie", admin)));
			expect("too long train name", 400, send(post("api/edit", "{\"op\":\"register\",\"depot\":\"" + depot
					+ "\",\"name\":\"" + "n".repeat(200) + "\",\"units\":[{\"model\":\"\",\"reversed\":false}]}", admin)));
			expect("nonsense coupling", 400, send(post("api/edit", "{\"op\":\"coupleDeparture\",\"id\":\"" + depot
					+ "\",\"departure\":\"zzz\",\"with\":\"zzz\"}", admin)));
			expect("nonsense marker setting", 400, send(post("api/edit", "{\"op\":\"setMarker\",\"id\":\"zzz\",\"kmh\":5}", admin)));
			expect("nonsense id", 400, send(post("api/edit", "{\"op\":\"deleteMarker\",\"id\":\"zzz\"}", admin)));

			server.runCommand("rail web revoke " + codes[0]);
			context.waitTicks(5);
			expect("session after revoke", 403, send(request("api/editor").header("Cookie", admin)));

			// guessing: one address gets blocked, another (as reported by the proxy) does not
			int last = 0;
			for (int i = 0; i < 14; i++) {
				last = send(post("api/login", login(codes[0], "WRONG-WRONG"), null)
						.header("X-Forwarded-For", "203.0.113.7")).statusCode();
			}
			String fresh = server.computeOnServer(s -> {
				var player = s.getPlayerList().getPlayers().get(0);
				return WebServer.AUTH.issue(player.getUUID(), codes[0]);
			});
			expect("guesser blocked even with the right code", 401,
					send(post("api/login", login(codes[0], fresh), null).header("X-Forwarded-For", "203.0.113.7")));
			expect("the owner is not affected", 200,
					send(post("api/login", login(codes[0], fresh), null).header("X-Forwarded-For", "198.51.100.1")));

			var flood = new java.util.ArrayList<CompletableFuture<HttpResponse<String>>>();
			for (int i = 0; i < 300; i++) {
				flood.add(http.sendAsync(request("api/me").header("X-Forwarded-For", "192.0.2.200").build(),
						HttpResponse.BodyHandlers.ofString()));
			}
			long limited = flood.stream().map(this::await).filter(r -> r.statusCode() == 429).count();
			check("flood of 300 requests: " + limited + " refused", limited > 100);
			expect("others are still served during it", 200,
					send(request("api/me").header("X-Forwarded-For", "192.0.2.201")));

			// published behind a proxy with TLS
			server.runOnServer(s -> RailMod.config().web.publicUrl = "https://rail.example.com/");
			String code = server.computeOnServer(s -> WebServer.AUTH.issue(UUID.randomUUID(), "Guest"));
			var published = send(post("api/login", login("Guest", code), null));
			String secure = published.headers().firstValue("Set-Cookie").orElse("");
			check("published: Secure __Host- cookie and HSTS", secure.startsWith("__Host-railsession=")
					&& secure.contains("; Secure") && published.headers().firstValue("Strict-Transport-Security").isPresent());
			check("published: the public Host name is accepted", raw("rail.example.com").startsWith("HTTP/1.1 200"));
			server.runOnServer(s -> RailMod.config().web.publicUrl = "");
		}
		if (failures > 0) {
			throw new AssertionError(failures + " web security checks failed");
		}
		LOG.info("ALL CHECKS PASSED");
	}

	private HttpRequest.Builder request(String path) {
		return HttpRequest.newBuilder(URI.create(base + path));
	}

	private HttpRequest.Builder post(String path, String body, String cookie) {
		var builder = request(path).header("X-Rail", "1").POST(HttpRequest.BodyPublishers.ofString(body));
		if (cookie != null) {
			builder.header("Cookie", cookie);
		}
		return builder;
	}

	private static String login(String name, String code) {
		return "{\"name\":\"" + name + "\",\"code\":\"" + code + "\"}";
	}

	private <T> T await(CompletableFuture<T> future) {
		while (!future.isDone()) {
			context.waitTick();
		}
		return future.join();
	}

	private HttpResponse<String> send(HttpRequest.Builder builder) {
		return await(http.sendAsync(builder.build(), HttpResponse.BodyHandlers.ofString()));
	}

	/** A request with any Host header, which the Java client does not allow. */
	private String raw(String host) {
		return await(CompletableFuture.supplyAsync(() -> {
			URI uri = URI.create(base);
			try (Socket socket = new Socket(uri.getHost(), uri.getPort())) {
				socket.getOutputStream().write(("GET /api/me HTTP/1.1\r\nHost: " + host
						+ "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
				return new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
			} catch (IOException e) {
				return e.toString();
			}
		}));
	}

	private static String cookie(HttpResponse<String> response) {
		return response.headers().firstValue("Set-Cookie").orElse("none=").split(";")[0];
	}

	private void expect(String what, int status, HttpResponse<String> response) {
		check(what + " -> " + response.statusCode(), response.statusCode() == status);
	}

	private void check(String what, boolean ok) {
		if (ok) {
			LOG.info("PASS: {}", what);
		} else {
			failures++;
			LOG.error("FAIL: {}", what);
		}
	}
}
