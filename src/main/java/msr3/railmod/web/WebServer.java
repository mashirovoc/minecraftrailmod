package msr3.railmod.web;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import com.sun.net.httpserver.Headers;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * The built-in web server (SPEC §14.2), written to be published behind a reverse proxy
 * that does TLS (see docs/web.md). By default it listens on this computer only.
 *
 * Everything that touches the game runs on the server thread, and what anyone can ask
 * for repeatedly is cached so that requests cannot load the game.
 */
public final class WebServer {
	private static final Gson GSON = new Gson();
	private static final int MAX_BODY = 64 * 1024;
	private static final long CACHE_MILLIS = 1500;
	private static final Set<String> FILES = Set.of("index.html", "app.js", "style.css");
	public static final WebAuth AUTH = new WebAuth(System::currentTimeMillis);
	/** Per client: a page polls twice a second at most and loads some textures at once. */
	private static final WebSecurity.RateLimiter REQUESTS =
			new WebSecurity.RateLimiter(20, 120, System::currentTimeMillis);

	private static HttpServer http;
	private static ThreadPoolExecutor pool;
	private static volatile MinecraftServer server;

	private record Cached(byte[] json, long at) {
	}

	private static final Map<String, Cached> CACHE = new HashMap<>();
	private static final Map<String, byte[]> MODELS = new LinkedHashMap<>(16, 0.75f, true) {
		@Override
		protected boolean removeEldestEntry(Map.Entry<String, byte[]> eldest) {
			return size() > 8;
		}
	};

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
		var config = RailMod.config().web;
		if (!config.publicUrl.isBlank()) {
			return config.publicUrl.endsWith("/") ? config.publicUrl : config.publicUrl + "/";
		}
		String host = config.bind.equals("0.0.0.0") || config.bind.equals("127.0.0.1") ? "127.0.0.1" : config.bind;
		return "http://" + host + ":" + http.getAddress().getPort() + "/";
	}

	private static void start(MinecraftServer minecraft) {
		var config = RailMod.config().web;
		if (!config.enabled) {
			return;
		}
		server = minecraft;
		// the JDK server's own limits against slow or endless connections; read when it first loads
		setIfAbsent("sun.net.httpserver.maxReqTime", "10");
		setIfAbsent("sun.net.httpserver.maxRspTime", "60");
		setIfAbsent("sun.net.httpserver.idleInterval", "30");
		setIfAbsent("jdk.httpserver.maxConnections", "256");
		try {
			http = HttpServer.create(new InetSocketAddress(config.bind, config.port), 64);
			pool = new ThreadPoolExecutor(4, 8, 30, TimeUnit.SECONDS, new ArrayBlockingQueue<>(64), task -> {
				Thread thread = new Thread(task, "msr3railmod-web");
				thread.setDaemon(true);
				return thread;
			});
			http.setExecutor(pool);
			http.createContext("/", WebServer::handle);
			http.start();
			RailMod.LOGGER.info("Web map at {}", url());
			if (!config.publicUrl.isBlank() && !minecraft.usesAuthentication()) {
				RailMod.LOGGER.warn("online-mode is off: anyone can join under an administrator's name and get a web "
						+ "login. Do not publish the web server like this.");
			}
		} catch (IOException e) {
			http = null;
			RailMod.LOGGER.warn("Cannot start the web server on {}:{}: {}", config.bind, config.port, e.toString());
		}
	}

	private static void setIfAbsent(String key, String value) {
		if (System.getProperty(key) == null) {
			System.setProperty(key, value);
		}
	}

	private static void stop() {
		if (http != null) {
			http.stop(0);
			pool.shutdownNow();
			http = null;
		}
		synchronized (CACHE) {
			CACHE.clear();
		}
	}

	private static <T> T onServer(Supplier<T> task) throws Exception {
		return server.submit(task).get(10, TimeUnit.SECONDS);
	}

	/** One computation for all requests of the same moment. */
	private static byte[] cached(String key, Supplier<JsonObject> compute) throws Exception {
		synchronized (CACHE) {
			Cached entry = CACHE.get(key);
			long now = System.currentTimeMillis();
			if (entry == null || now - entry.at() > CACHE_MILLIS) {
				entry = new Cached(bytes(onServer(compute)), now);
				CACHE.put(key, entry);
			}
			return entry.json();
		}
	}

	private static String client(HttpExchange exchange) {
		return WebSecurity.clientAddress(exchange.getRemoteAddress().getAddress().getHostAddress(),
				exchange.getRequestHeaders().getFirst("X-Forwarded-For"), RailMod.config().web.trustedProxies);
	}

	private static boolean secure() {
		return RailMod.config().web.publicUrl.startsWith("https://");
	}

	/** The __Host- prefix makes the browser insist on Secure and no other domain. */
	private static String cookieName() {
		return secure() ? "__Host-railsession" : "railsession";
	}

	private static String cookie(String value, int maxAge) {
		return cookieName() + "=" + value + "; HttpOnly; SameSite=Strict; Path=/; Max-Age=" + maxAge
				+ (secure() ? "; Secure" : "");
	}

	private static void securityHeaders(Headers headers) {
		headers.set("X-Content-Type-Options", "nosniff");
		headers.set("X-Frame-Options", "DENY");
		headers.set("Referrer-Policy", "no-referrer");
		headers.set("Cross-Origin-Resource-Policy", "same-origin");
		headers.set("Cross-Origin-Opener-Policy", "same-origin");
		headers.set("Permissions-Policy", "camera=(), microphone=(), geolocation=()");
		headers.set("Content-Security-Policy", "default-src 'self'; img-src 'self' blob: data:; object-src 'none'; "
				+ "base-uri 'none'; form-action 'self'; frame-ancestors 'none'");
		if (secure()) {
			headers.set("Strict-Transport-Security", "max-age=31536000");
		}
	}

	private static void handle(HttpExchange exchange) {
		try (exchange) {
			securityHeaders(exchange.getResponseHeaders());
			String method = exchange.getRequestMethod();
			if (!method.equals("GET") && !method.equals("POST")) {
				json(exchange, 405, error("method"));
				return;
			}
			if (!WebSecurity.hostAllowed(exchange.getRequestHeaders().getFirst("Host"), RailMod.config().web.publicUrl)) {
				json(exchange, 403, error("forbidden"));
				return;
			}
			if (!REQUESTS.allow(client(exchange))) {
				exchange.getResponseHeaders().set("Retry-After", "5");
				json(exchange, 429, error("slow_down"));
				return;
			}
			String path = exchange.getRequestURI().getPath();
			try {
				if (path.startsWith("/api/")) {
					exchange.getResponseHeaders().set("Cache-Control", "no-store");
					api(exchange, path.substring(5));
				} else {
					file(exchange, path);
				}
			} catch (JsonParseException | IllegalStateException | NullPointerException | NumberFormatException
					| UnsupportedOperationException | StackOverflowError e) {
				json(exchange, 400, error("invalid"));
			}
		} catch (Exception e) {
			// details stay in the log; the client learns nothing
			RailMod.LOGGER.warn("Web request failed: {}", e.toString());
		}
	}

	private static void file(HttpExchange exchange, String path) throws IOException {
		String file = path.equals("/") ? "index.html" : path.substring(1);
		if (!FILES.contains(file)) {
			json(exchange, 404, error("not_found"));
			return;
		}
		try (InputStream in = WebServer.class.getResourceAsStream("/msr3railmod/web/" + file)) {
			String type = file.endsWith(".js") ? "text/javascript" : file.endsWith(".css") ? "text/css" : "text/html";
			send(exchange, 200, type + "; charset=utf-8", in.readAllBytes());
		}
	}

	private static String token(HttpExchange exchange) {
		String name = cookieName();
		for (String header : exchange.getRequestHeaders().getOrDefault("Cookie", List.of())) {
			for (String part : header.split(";")) {
				String[] pair = part.strip().split("=", 2);
				if (pair.length == 2 && pair[0].equals(name)) {
					return pair[1];
				}
			}
		}
		return null;
	}

	private static Map<String, String> query(HttpExchange exchange) {
		Map<String, String> values = new HashMap<>();
		String raw = exchange.getRequestURI().getRawQuery();
		if (raw != null && raw.length() < 1000) {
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
		JsonObject body = null;
		if (post) {
			Headers headers = exchange.getRequestHeaders();
			// cross-site request forgery: other sites can neither set this header nor fake Origin
			if (!"1".equals(headers.getFirst("X-Rail")) || !WebSecurity.originAllowed(headers.getFirst("Origin"),
					headers.getFirst("Host"), RailMod.config().web.publicUrl)) {
				json(exchange, 403, error("forbidden"));
				return;
			}
			byte[] bytes = exchange.getRequestBody().readNBytes(MAX_BODY + 1);
			if (bytes.length > MAX_BODY) {
				json(exchange, 413, error("too_large"));
				return;
			}
			body = bytes.length == 0 ? new JsonObject()
					: JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
		}

		if (path.equals("login") && post) {
			String name = body.get("name").getAsString();
			String code = body.get("code").getAsString();
			if (name.length() > 32 || code.length() > 32) {
				json(exchange, 400, error("invalid"));
				return;
			}
			String session = AUTH.login(name, code, client(exchange));
			// the name is whatever was typed: keep it from forging log lines
			String shown = name.replaceAll("[^A-Za-z0-9_]", "?");
			if (session == null) {
				RailMod.LOGGER.info("Web login failed for '{}' from {}", shown, client(exchange));
				json(exchange, 401, error("bad_code"));
				return;
			}
			RailMod.LOGGER.info("Web login of {} from {}", shown, client(exchange));
			exchange.getResponseHeaders().set("Set-Cookie", cookie(session, 43200));
			json(exchange, 200, new JsonObject());
			return;
		}
		if (path.equals("logout") && post) {
			AUTH.logout(token(exchange));
			exchange.getResponseHeaders().set("Set-Cookie", cookie("", 0));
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
				send(exchange, 200, "application/json; charset=utf-8", cached("map", () -> WebData.passengerMap(server)));
			}
			case "editor" -> {
				if (!role.atLeast(Role.BUILDER)) {
					json(exchange, 403, error("forbidden"));
					return;
				}
				send(exchange, 200, "application/json; charset=utf-8",
						cached("editor." + role, () -> WebData.editor(server, role)));
			}
			case "edit" -> {
				if (!post || user == null) {
					json(exchange, 403, error("forbidden"));
					return;
				}
				String op = body.get("op").getAsString();
				if (!role.atLeast(WebData.needed(op))) {
					json(exchange, 403, error("forbidden"));
					return;
				}
				JsonObject edit = body;
				String failure = onServer(() -> WebData.edit(server, edit, user.id()));
				synchronized (CACHE) {
					CACHE.clear();
				}
				RailMod.LOGGER.info("Web edit by {}: {} -> {}", user.name(), op.replaceAll("[^A-Za-z]", "?"),
						failure == null ? "ok" : failure);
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
					String id = request.getOrDefault("id", "");
					byte[] model;
					synchronized (MODELS) {
						model = MODELS.computeIfAbsent(id, key -> bytes(WebModels.model(key)));
					}
					send(exchange, 200, "application/json; charset=utf-8", model);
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

	/** Drops cached pack models, after /rail reload. */
	public static void forgetModels() {
		synchronized (MODELS) {
			MODELS.clear();
		}
	}

	private static byte[] bytes(Object value) {
		return GSON.toJson(value).getBytes(StandardCharsets.UTF_8);
	}

	private static JsonObject error(String key) {
		JsonObject object = new JsonObject();
		object.addProperty("error", key);
		return object;
	}

	private static void json(HttpExchange exchange, int status, Object value) throws IOException {
		send(exchange, status, "application/json; charset=utf-8", bytes(value));
	}

	private static void send(HttpExchange exchange, int status, String type, byte[] bytes) throws IOException {
		exchange.getResponseHeaders().set("Content-Type", type);
		exchange.sendResponseHeaders(status, bytes.length);
		try (OutputStream out = exchange.getResponseBody()) {
			out.write(bytes);
		}
	}
}
