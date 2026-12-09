package msr3.railmod.rtm;

import org.mozilla.javascript.Context;
import org.mozilla.javascript.ContextFactory;
import org.mozilla.javascript.Function;
import org.mozilla.javascript.NativeArray;
import org.mozilla.javascript.Scriptable;
import org.mozilla.javascript.ScriptableObject;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Runs one vehicle script (SPEC §10.4). Scripts are untrusted: the interpreter has no
 * Java access at all (so no files or network), and each call has a time limit.
 * A script that fails is switched off; the caller keeps showing the static model.
 */
public final class ScriptHost {
	/** data holds RTM's train state values by id (0 direction, 4 doors, 6 pantograph...). */
	public record State(int id, long tick, int[] data, double speedKmh, int notch, double[] config) {
		public State(int id, long tick, int[] data, double speedKmh, int notch) {
			this(id, tick, data, speedKmh, notch, new double[4]);
		}
	}

	/** Draw the named objects with a 3x4 row-major transform. */
	public record Draw(List<String> objects, float[] matrix, boolean fullBright, int pass) {
	}

	public record Sound(boolean stop, String sound, float volume, float pitch, boolean loop) {
	}

	private static final long TIME_LIMIT_NANOS = 100_000_000L;

	private static final class Limited extends ContextFactory {
		long deadline;

		@Override
		protected Context makeContext() {
			Context context = super.makeContext();
			context.setOptimizationLevel(-1);
			context.setLanguageVersion(Context.VERSION_ES6);
			context.setInstructionObserverThreshold(5000);
			context.setMaximumInterpreterStackDepth(200);
			context.setClassShutter(name -> false);
			return context;
		}

		@Override
		protected void observeInstructionCount(Context context, int count) {
			if (System.nanoTime() > deadline) {
				// an Error, so that the script cannot catch it
				throw new Error("script took too long");
			}
		}
	}

	private final Limited factory = new Limited();
	private Scriptable scope;
	private String failure;

	public ScriptHost(String source) {
		this(source, "");
	}

	/** name is the model's own name, which some scripts use to pick their settings. */
	public ScriptHost(String source, String name) {
		run(context -> {
			scope = context.initSafeStandardObjects();
			context.evaluateString(scope, api(), "rtm-api", 1, null);
			// scripts import Java packages by name; make every one they mention an empty object
			var mentioned = new java.util.LinkedHashSet<String>();
			var matcher = java.util.regex.Pattern.compile("Packages\\.([A-Za-z0-9_.]{1,120})").matcher(source);
			while (matcher.find() && mentioned.size() < 300) {
				mentioned.add(matcher.group(1));
			}
			for (String path : mentioned) {
				context.evaluateString(scope, "__package('" + path + "');", "rtm-api", 1, null);
			}
			context.evaluateString(scope, source, "pack-script", 1, null);
			if (scope.get("init", scope) instanceof Function init) {
				Object modelSet = ((Function) scope.get("__modelSet", scope)).call(context, scope, scope, new Object[] {name});
				Object modelObj = ((Function) scope.get("__modelObj", scope)).call(context, scope, scope, new Object[0]);
				init.call(context, scope, scope, new Object[] {modelSet, modelObj});
			}
			return null;
		});
	}

	/** Why the script was switched off, or null while it works. */
	public String failure() {
		return failure;
	}

	public List<Draw> frame(State state) {
		return run(context -> {
			List<Draw> draws = new ArrayList<>();
			for (Object item : call(context, "__frame", state)) {
				Scriptable draw = (Scriptable) item;
				List<String> names = new ArrayList<>();
				((NativeArray) ScriptableObject.getProperty(draw, "names")).forEach(n -> names.add(Context.toString(n)));
				NativeArray values = (NativeArray) ScriptableObject.getProperty(draw, "matrix");
				float[] matrix = new float[12];
				for (int i = 0; i < 12; i++) {
					matrix[i] = (float) Context.toNumber(values.get(i));
				}
				draws.add(new Draw(names, matrix, Context.toBoolean(ScriptableObject.getProperty(draw, "full")),
						(int) Context.toNumber(ScriptableObject.getProperty(draw, "pass"))));
			}
			return draws;
		});
	}

	public List<Sound> sounds(State state) {
		return run(context -> {
			List<Sound> sounds = new ArrayList<>();
			for (Object item : call(context, "__sound", state)) {
				Scriptable s = (Scriptable) item;
				sounds.add(new Sound(Context.toBoolean(ScriptableObject.getProperty(s, "stop")),
						Context.toString(ScriptableObject.getProperty(s, "sound")),
						number(s, "volume"), number(s, "pitch"),
						Context.toBoolean(ScriptableObject.getProperty(s, "loop"))));
			}
			return sounds;
		});
	}

	/** Which objects of a rail model the script wants on the piece at 'position' along the track. */
	public List<String> railObjects(List<String> names, int position) {
		return run(context -> {
			if (!(scope.get("shouldRenderObject", scope) instanceof Function test)) {
				return names;
			}
			return names.stream().filter(name -> Context.toBoolean(
					test.call(context, scope, scope, new Object[] {null, name, 0, position}))).toList();
		});
	}

	public void forget(int id) {
		run(context -> ((Function) scope.get("__forget", scope)).call(context, scope, scope, new Object[] {id}));
	}

	private static float number(Scriptable object, String key) {
		double value = Context.toNumber(ScriptableObject.getProperty(object, key));
		return Double.isFinite(value) ? (float) value : 0;
	}

	private NativeArray call(Context context, String name, State state) {
		Scriptable object = context.newObject(scope);
		ScriptableObject.putProperty(object, "id", state.id());
		ScriptableObject.putProperty(object, "tick", (double) state.tick());
		ScriptableObject.putProperty(object, "speed", state.speedKmh());
		ScriptableObject.putProperty(object, "notch", state.notch());
		Object[] data = new Object[state.data().length];
		for (int i = 0; i < data.length; i++) {
			data[i] = state.data()[i];
		}
		ScriptableObject.putProperty(object, "data", context.newArray(scope, data));
		Object[] config = new Object[state.config().length];
		for (int i = 0; i < config.length; i++) {
			config[i] = state.config()[i];
		}
		ScriptableObject.putProperty(object, "config", context.newArray(scope, config));
		return (NativeArray) ((Function) scope.get(name, scope)).call(context, scope, scope, new Object[] {object});
	}

	private interface Action<T> {
		T apply(Context context);
	}

	private <T> T run(Action<T> action) {
		if (failure != null) {
			return null;
		}
		factory.deadline = System.nanoTime() + TIME_LIMIT_NANOS * (scope == null ? 10 : 1);
		try (Context context = factory.enterContext()) {
			return action.apply(context);
		} catch (RuntimeException | Error e) {
			if (e instanceof VirtualMachineError) {
				failure = "out of resources";
			} else {
				failure = String.valueOf(e.getMessage());
			}
			return null;
		}
	}

	private static String api() {
		try (InputStream in = ScriptHost.class.getResourceAsStream("/msr3railmod/rtm-api.js")) {
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		} catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}
}
