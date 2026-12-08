package msr3.railmod.rtm;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RtmTest {
	private static final String MQO = """
			Metasequoia Document
			Format Text Ver 1.1
			Material 1 {
				"mat1" col(1 1 1 1)
			}
			Object "body" {
				vertex 4 {
					0 0 0
					100 0 0
					100 0 200
					0 0 200
				}
				face 1 {
					4 V(0 1 2 3) M(0) UV(0 0 1 0 1 1 0 1)
				}
			}
			Eof
			""";

	@Test
	void readsMqoInMetres() throws IOException {
		var face = MqoParser.parse(MQO).faces().get(0);
		assertEquals("mat1", face.material());
		assertEquals(2, face.corners()[2].z(), 1e-9);
		assertEquals(1, Math.abs(face.normal().y()), 1e-9);
		assertThrows(IOException.class, () -> MqoParser.parse("Object \"x\" {\nface 1 {\n3 V(0 1 2)\n}\n}"));
	}

	@Test
	void addsTheOtherHalfOfAMirroredObject() throws IOException {
		var faces = MqoParser.parse(MQO.replace("Object \"body\" {", "Object \"body\" {\nmirror 1\nmirror_axis 1"))
				.faces();
		assertEquals(2, faces.size());
		assertEquals(-1, faces.get(1).corners()[1].x(), 1e-9);
	}

	@Test
	void readsObj() throws IOException {
		var model = ObjParser.parse("v 0 0 0\nv 1 0 0\nv 1 1 0\nv 0 1 0\nvt 0 0\nusemtl m\nf 1/1 2/1 3/1 4/1\n");
		assertEquals(2, model.faces().size());
		assertEquals(1, model.faces().get(0).uv()[1], 1e-6);
	}

	@Test
	void loadsVehiclesFromAZipAndConvertsRtmUnits(@TempDir Path folder) throws IOException {
		String json = """
				{"trainName":"test","trainDistance":9.0,"accelerateion":0.0025,"maxSpeed":[0.3,1.5],
				 "trainModel2":{"modelFile":"a/b.mqo","textures":[["mat1","textures/t.png","AlphaBlend"]]},
				 "seatPos":[[16,3,112,2]],"playerPos":[[0.8,0.25,7.7]]}
				""";
		try (var zip = new ZipOutputStream(Files.newOutputStream(folder.resolve("pack.zip")))) {
			zip.putNextEntry(new ZipEntry("mods/RTM/train/ModelTrain_test.json"));
			zip.write(json.getBytes());
			zip.putNextEntry(new ZipEntry("assets/minecraft/models/a/b.mqo"));
			zip.write(MQO.getBytes());
			zip.putNextEntry(new ZipEntry("mods/RTM/train/ModelTrain_broken.json"));
			zip.write("{".getBytes());
		}
		RtmPacks.load(folder);
		var vehicle = RtmPacks.vehicles().get("test");
		assertEquals(1, RtmPacks.vehicles().size());
		assertEquals(18, vehicle.spec().carLength(), 1e-9);
		assertEquals(1.0, vehicle.spec().acceleration(), 1e-9);
		assertEquals(30, vehicle.spec().maxSpeed(), 1e-9);
		assertEquals(7, vehicle.seats().get(0).z(), 1e-9);
		assertEquals(1, MqoParser.parse(PackFiles.text(PackFiles.read(vehicle.pack(), "a/b.mqo"))).faces().size());
		RtmPacks.load(folder.resolve("empty"));
	}
}
