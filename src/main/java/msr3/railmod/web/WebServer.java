package msr3.railmod.web;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import msr3.railmod.RailMod;
import msr3.railmod.permission.Role;
import msr3.railmod.permission.Roles;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.server.MinecraftServer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * The built-in web server (SPEC §14.2). It listens on this computer only unless the
 * config says otherwise. There is no TLS: publish it only behind a reverse proxy.
 * Everything that touches the game runs on the server thread.
 */
public final class WebServer {
	private static final Gson GSON = new Gson();
	private static final int MAX_BODY = 64 * 1024;
	private static final String COOKIE = "railsession";
	private static final Set<String> FILES = Set.of("index.html", "app.js", "style.css");
	public static final WebAuth AUTH = new WebAuth(System::currentTimeMillis);

	private static HttpServer http;
	private static ExecutorService pool;
	private static MinecraftServer server;

	private WebServer() {
	}

	public static void register() {
		ServerLifecycleEvents.SERVER_STARTED.register(WebServer::start);
		ServerLifecycleEvents.SERVER_STOPPING.register(s -> stop());
	}

	/** The address to show players, or null while the web server is not running. */
	public static String url() {
		if (http == null) {
			return null;
		}
		String bind = RailMod.config().web.bind;
		String host = bind.equals("0.0.0.0") || bind.equals("127.0.0.1") ? "127.0.0.1" : bind;
		return "http://" + host + ":" + http.getAddress().getPort() + "/";
	}

	private static void start(MinecraftServer minecraft) {
		var config = RailMod.config().web;
		if (!config.enabled) {
			return;
		}
		server = minecraft;
		try {
			http = HttpServer.create(new InetSocketAddress(config.bind, config.port), 32);
			pool = Executors.newFixedThreadPool(4, task -> {
				Thread thread = new Thread(task, "msr3railmod-web");
				thread.setDaemon(true);
				return thread;
			});
			http.setExecutor(pool);
			http.createContext("/", WebServer::handle);
			http.start();
			RailMod.LOGGER.info("Web map at {}", url());
		} catch (IOException e) {
			http = null;
			RailMod.LOGGER.warn("Cannot start the web server on {}:{}: {}", config.bind, config.port, e.toString());
		}
	}

	private static void stop() {
		if (http != null) {
			http.stop(0);
			pool.shutdownNow();
			http = null;
		}
	}

	private static <T> T onServer(Supplier<T> task) throws Exception {
		return server.submit(task).get(10, TimeUnit.SECONDS);
	}

	private static void handle(HttpExchange exchange) {
		try (exchange) {
			var headers = exchange.getResponseHeaders();
			headers.set("X-Content-Type-Options", "nosniff");
			headers.set("Referrer-Policy", "no-referrer");
			headers.set("Content-Security-Policy",
					"default-src 'self'; img-src 'self' blob: data:; style-src 'self' 'unsafe-inline'; frame-ancestors 'none'");
			if (!hostAllowed(exchange)) {
				send(exchange, 403, "text/plain", "forbidden".getBytes());
				return;
			}
			String path = exchange.getRequestURI().getPath();
			if (path.startsWith("/api/")) {
				headers.set("Cache-Control", "no-store");
				api(exchange, path.substring(5));
			} else {
				String file = path.equals("/") ? "index.html" : path.substring(1);
				if (!FILES.contains(file)) {
					send(exchange, 404, "text/plain", "not found".getBytes());
					return;
				}
				try (InputStream in = WebServer.class.getResourceAsStream("/msr3railmod/web/" + file)) {
					String type = file.endsWith(".js") ? "text/javascript" : file.endsWith(".css") ? "text/css" : "text/html";
					send(exchange, 200, type + "; charset=utf-8", in.readAllBytes());
				}
			}
		} catch (Exception e) {
			RailMod.LOGGER.warn("Web request failed: {}", e.toString());
		}
	}

	/** On a loopback bind only loopback host names are accepted, against DNS rebinding. */
	private static boolean hostAllowed(HttpExchange exchange) {
		if (!RailMod.config().web.bind.equals("127.0.0.1")) {
			return true;
		}
		String host = exchange.getRequestHeaders().getFirst("Host");
		if (host == null) {
			return false;
		}
		String name = host.toLowerCase(Locale.ROOT).replaceFirst(":\\d+$", "");
		return name.equals("127.0.0.1") || name.equals("localhost");
	}

	private static String token(HttpExchange exchange) {
		for (String header : exchange.getRequestHeaders().getOrDefault("Cookie", java.util.List.of())) {
			for (String part : header.split(";")) {
				String[] pair = part.strip().split("=", 2);
				if (pair.length == 2 && pair[0].equals(COOKIE)) {
					return pair[1];
				}
			}
		}
		return null;
	}

	private static Map<String, String> query(HttpExchange exchange) {
		Map<String, String> values = new HashMap<>();
		String raw = exchange.getRequestURI().getRawQuery();
		if (raw != null) {
			for (String part : raw.split("&")) {
				String[] pair = part.split("=", 2);
				if (pair.length == 2) {
					values.put(pair[0], URLDecoder.decode(pair[1], StandardCharsets.UTF_8));
				}
			}
		}
		return values;
	}

	private static void api(HttpExchange exchange, String path) throws Exception {
		boolean post = exchange.getRequestMethod().equals("POST");
		// the custom header cannot be sent by other sites' forms (cross-site request forgery)
		if (post && !"1".equals(exchange.getRequestHeaders().getFirst("X-Rail"))) {
			json(exchange, 403, error("forbidden"));
			return;
		}
		JsonObject body = null;
		if (post) {
			byte[] bytes = exchange.getRequestBody().readNBytes(MAX_BODY + 1);
			if (bytes.length > MAX_BODY) {
				json(exchange, 413, error("too_large"));
				return;
			}
			body = bytes.length == 0 ? new JsonObject()
					: JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
		}

		if (path.equals("login") && post) {
			String session = AUTH.login(body.get("name").getAsString(), body.get("code").getAsString(),
					exchange.getRemoteAddress().getAddress().getHostAddress());
			if (session == null) {
				json(exchange, 401, error("bad_code"));
				return;
			}
			exchange.getResponseHeaders().set("Set-Cookie",
					COOKIE + "=" + session + "; HttpOnly; SameSite=Strict; Path=/; Max-Age=43200");
			json(exchange, 200, new JsonObject());
			return;
		}
		if (path.equals("logout") && post) {
			AUTH.logout(token(exchange));
			exchange.getResponseHeaders().set("Set-Cookie", COOKIE + "=; Path=/; Max-Age=0");
			json(exchange, 200, new JsonObject());
			return;
		}

		// the role is looked up on every request, so taking it away works at once
		WebAuth.User user = AUTH.user(token(exchange));
		Role role = user == null ? Role.VISITOR
				: onServer(() -> Roles.of(server, new GameProfile(user.id(), user.name())));

		switch (path) {
			case "me" -> {
				JsonObject me = new JsonObject();
				me.addProperty("name", user == null ? null : user.name());
				me.addProperty("role", role.name());
				me.addProperty("publicMap", RailMod.config().web.publicMap);
				json(exchange, 200, me);
			}
			case "map" -> {
				if (user == null && !RailMod.config().web.publicMap) {
					json(exchange, 401, error("login"));
					return;
				}
				json(exchange, 200, onServer(() -> WebData.passengerMap(server)));
			}
			case "editor" -> {
				if (!role.atLeast(Role.BUILDER)) {
					json(exchange, 403, error("forbidden"));
					return;
				}
				Role mine = role;
				json(exchange, 200, onServer(() -> WebData.editor(server, mine)));
			}
			case "edit" -> {
				String op = post ? body.get("op").getAsString() : "";
				if (!post || !role.atLeast(WebData.needed(op))) {
					json(exchange, 403, error("forbidden"));
					return;
				}
				JsonObject edit = body;
				String failure = onServer(() -> WebData.edit(server, edit, user.id()));
				json(exchange, failure == null ? 200 : 400, failure == null ? new JsonObject() : error(failure));
			}
			// pack content is only for admins: handing it to the public would redistribute it
			case "model", "texture" -> {
				if (!role.atLeast(Role.ADMIN)) {
					json(exchange, 403, error("forbidden"));
					return;
				}
				var request = query(exchange);
				if (path.equals("model")) {
					json(exchange, 200, WebModels.model(request.getOrDefault("id", "")));
				} else {
					byte[] png = WebModels.texture(request.getOrDefault("id", ""), request.getOrDefault("file", ""));
					if (png == null) {
						json(exchange, 404, error("not_found"));
					} else {
						send(exchange, 200, "image/png", png);
					}
				}
			}
			default -> json(exchange, 404, error("not_found"));
		}
	}

	private static JsonObject error(String key) {
		JsonObject object = new JsonObject();
		object.addProperty("error", key);
		return object;
	}

	private static void json(HttpExchange exchange, int status, Object value) throws IOException {
		send(exchange, status, "application/json; charset=utf-8", GSON.toJson(value).getBytes(StandardCharsets.UTF_8));
	}

	private static void send(HttpExchange exchange, int status, String type, byte[] bytes) throws IOException {
		exchange.getResponseHeaders().set("Content-Type", type);
		exchange.sendResponseHeaders(status, bytes.length);
		try (OutputStream out = exchange.getResponseBody()) {
			out.write(bytes);
		}
	}
}
