package msr3.railmod.rtm;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.ZipInputStream;
import java.util.List;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Read access to a pack, either a zip or a folder. Packs are untrusted: nothing is
 * extracted, only entries that exist inside the pack can be read, and sizes are capped.
 */
public final class PackFiles {
	private static final int MAX_BYTES = 48 * 1024 * 1024;

	private PackFiles() {
	}

	/** All file names in the pack, with forward slashes. */
	// synchronized: ZipFile with a custom charset is not safe to use from several threads at once
	public static synchronized List<String> list(Path pack) throws IOException {
		if (inner(pack) != null) {
			return new ArrayList<>(nested(pack).keySet());
		}
		List<String> names = new ArrayList<>();
		if (Files.isDirectory(pack)) {
			try (Stream<Path> files = Files.walk(pack, 12)) {
				files.filter(Files::isRegularFile)
						.forEach(f -> names.add(pack.relativize(f).toString().replace('\\', '/')));
			}
		} else {
			try (ZipFile zip = new ZipFile(pack.toFile(), Charset.forName("windows-31j"))) {
				zip.stream().filter(e -> !e.isDirectory()).forEach(e -> names.add(e.getName()));
			}
		}
		return names;
	}

	/** Every pack folder or zip loaded, so that a pack can use the files of another one (RTM shares them). */
	private static volatile List<Path> all = List.of();

	public static void setAll(List<Path> packs) {
		all = List.copyOf(packs);
	}

	/**
	 * Reads the file whose name is 'path' or ends with "/path", in this pack or else in
	 * another loaded one: packs often build on the models and textures of another.
	 */
	public static byte[] read(Path pack, String path) throws IOException {
		try {
			return readOwn(pack, path);
		} catch (IOException first) {
			if (!String.valueOf(first.getMessage()).startsWith("not in the pack")) {
				throw first;
			}
			Path outer = outer(pack);
			for (Path other : all) {
				if (!other.equals(outer)) {
					try {
						return readOwn(other, path);
					} catch (IOException ignored) {
						// not there either
					}
				}
			}
			throw first;
		}
	}

	private static Path outer(Path pack) {
		String name = pack.getFileName().toString();
		int mark = name.indexOf('!');
		return mark < 0 ? pack : pack.resolveSibling(name.substring(0, mark));
	}

	private static synchronized byte[] readOwn(Path pack, String path) throws IOException {
		if (inner(pack) != null) {
			for (var entry : nested(pack).entrySet()) {
				if (entry.getKey().equals(path) || entry.getKey().endsWith("/" + path)) {
					return entry.getValue();
				}
			}
			throw new IOException("not in the pack: " + path);
		}
		String name = list(pack).stream()
				.filter(n -> n.equals(path) || n.endsWith("/" + path))
				.findFirst()
				.orElseThrow(() -> new IOException("not in the pack: " + path));
		if (Files.isDirectory(pack)) {
			try (InputStream in = Files.newInputStream(pack.resolve(name))) {
				return limited(in, path);
			}
		}
		try (ZipFile zip = new ZipFile(pack.toFile(), Charset.forName("windows-31j"))) {
			ZipEntry entry = zip.getEntry(name);
			try (InputStream in = zip.getInputStream(entry)) {
				return limited(in, path);
			}
		}
	}

	/** A zip stored inside a pack zip, addressed as "outer.zip!inner.zip". */
	public static Path nestedPack(Path pack, String entry) {
		return pack.resolveSibling(pack.getFileName() + "!" + entry.replace('/', '!'));
	}

	private static String inner(Path pack) {
		String name = pack.getFileName().toString();
		int mark = name.indexOf('!');
		return mark < 0 ? null : name.substring(mark + 1).replace('!', '/');
	}

	private static final Map<Path, Map<String, byte[]>> NESTED = new ConcurrentHashMap<>();

	/** Forgets cached inner zips, for reloading. */
	public static void forget() {
		NESTED.clear();
	}

	/** The inner zip is held in memory; nothing is written to disk. */
	private static Map<String, byte[]> nested(Path pack) throws IOException {
		Map<String, byte[]> cached = NESTED.get(pack);
		if (cached != null) {
			return cached;
		}
		String name = pack.getFileName().toString();
		byte[] zip = read(pack.resolveSibling(name.substring(0, name.indexOf('!'))), inner(pack));
		Map<String, byte[]> files = new LinkedHashMap<>();
		long total = 0;
		try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip), Charset.forName("windows-31j"))) {
			for (ZipEntry entry = in.getNextEntry(); entry != null; entry = in.getNextEntry()) {
				if (!entry.isDirectory()) {
					byte[] bytes = limited(in, entry.getName());
					total += bytes.length;
					if (total > MAX_BYTES * 4L || files.size() > 5000) {
						throw new IOException("inner zip too large");
					}
					files.put(entry.getName(), bytes);
				}
			}
		}
		NESTED.put(pack, files);
		return files;
	}

	private static byte[] limited(InputStream in, String path) throws IOException {
		byte[] bytes = in.readNBytes(MAX_BYTES + 1);
		if (bytes.length > MAX_BYTES) {
			throw new IOException("file too large: " + path);
		}
		return bytes;
	}

	/** UTF-8, falling back to Shift_JIS which many Japanese packs use. */
	public static String text(byte[] bytes) {
		try {
			String text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
					.decode(ByteBuffer.wrap(bytes)).toString();
			return text.startsWith("\uFEFF") ? text.substring(1) : text;
		} catch (CharacterCodingException e) {
			return new String(bytes, Charset.forName("windows-31j"));
		}
	}
}
