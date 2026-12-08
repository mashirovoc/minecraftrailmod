package msr3.railmod.rtm;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class ScriptHostTest {
	private static final String DOORS = """
			importPackage(Packages.org.lwjgl.opengl);
			function init(a, b) { door = renderer.registerParts(new Parts("door")); }
			function render(entity, pass, par3) {
				var map = entity.getResourceState().getDataMap();
				var move = map.getDouble("move");
				if (pass == 0 && entity.getVehicleState(TrainState.getStateType(4)) == 2) {
					move += 0.1;
					map.setDouble("move", move, 0);
				}
				GL11.glPushMatrix();
				GL11.glTranslatef(0, 0, move);
				if (pass == 0) door.render(renderer);
				GL11.glPopMatrix();
			}
			function onUpdate(su) { su.playSound("d", "train.run", su.getSpeed() / 100, 1.5, true); }
			""";

	private static ScriptHost.State state(int id, int doors) {
		return new ScriptHost.State(id, 1, new int[] {0, 0, 0, 0, doors}, 50, 3);
	}

	@Test
	void movesPartsAndKeepsStatePerCar() {
		var host = new ScriptHost(DOORS);
		host.frame(state(1, 2));
		List<ScriptHost.Draw> second = host.frame(state(1, 2));
		assertEquals(List.of("door"), second.get(0).objects());
		assertEquals(0.2f, second.get(0).matrix()[11], 1e-6);
		assertEquals(0f, host.frame(state(2, 0)).get(0).matrix()[11], 1e-6);
		assertEquals(new ScriptHost.Sound(false, "d:train.run", 0.5f, 1.5f, true), host.sounds(state(1, 0)).get(0));
		assertNull(host.failure());
	}

	@Test
	void cannotReachJavaOrRunForever() {
		var java = new ScriptHost("var f = new java.io.File('x'); f.createNewFile();");
		assertNotNull(java.failure());
		var system = new ScriptHost("java.lang.System.exit(1);");
		assertNotNull(system.failure());
		var loop = new ScriptHost("function render() { try { while (true) {} } catch (e) {} while (true) {} }");
		assertNull(loop.frame(state(1, 0)));
		assertNotNull(loop.failure());
	}
}
