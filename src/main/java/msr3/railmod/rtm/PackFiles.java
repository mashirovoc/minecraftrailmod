package msr3.railmod.rtm;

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
	public static List<String> list(Path pack) throws IOException {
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

	/** Reads the file whose name is 'path' or ends with "/path". */
	public static byte[] read(Path pack, String path) throws IOException {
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
