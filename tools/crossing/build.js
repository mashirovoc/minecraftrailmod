// Turns a Unity crossing alarm package (binary FBX + PNG textures) into a road pack this mod reads.
// The result is made on the user's own machine from their own copy; it is never part of this project.
//   node tools/crossing/build.js <folder the zip was unpacked to> <out.zip>
const fs = require('fs');
const path = require('path');
const zlib = require('zlib');
const { parse, child, all } = require('./fbx.js');

function find(folder, test) {
	const found = [];
	for (const entry of fs.readdirSync(folder, { withFileTypes: true })) {
		const full = path.join(folder, entry.name);
		if (entry.isDirectory()) found.push(...find(full, test));
		else if (test(entry.name)) found.push(full);
	}
	return found;
}

/** Triangles with positions in metres, y up, and texture coordinates. */
function triangles(file) {
	const geometry = child(child(parse(fs.readFileSync(file)), 'Objects'), 'Geometry');
	const vertices = child(geometry, 'Vertices').props[0];
	const index = child(geometry, 'PolygonVertexIndex').props[0];
	const layer = child(geometry, 'LayerElementUV');
	const uv = child(layer, 'UV').props[0];
	const uvIndex = child(layer, 'UVIndex')?.props[0];
	const out = [];
	let polygon = [];
	for (let i = 0; i < index.length; i++) {
		const last = index[i] < 0;
		const v = last ? ~index[i] : index[i];
		const t = uvIndex ? uvIndex[i] : i;
		// the file's model is z up (it is stood up by turning -90 degrees about x)
		polygon.push({ p: [vertices[v * 3], vertices[v * 3 + 2], -vertices[v * 3 + 1]], t: [uv[t * 2], uv[t * 2 + 1]] });
		if (last) {
			for (let k = 1; k + 1 < polygon.length; k++) out.push([polygon[0], polygon[k], polygon[k + 1]]);
			polygon = [];
		}
	}
	return out;
}

const middle = tri => [0, 1, 2].map(i => (tri[0].p[i] + tri[1].p[i] + tri[2].p[i]) / 3);
const normal = tri => {
	const [a, b, c] = tri.map(x => x.p);
	const u = b.map((v, i) => v - a[i]), w = c.map((v, i) => v - a[i]);
	return [u[1] * w[2] - u[2] * w[1], u[2] * w[0] - u[0] * w[2], u[0] * w[1] - u[1] * w[0]];
};

// where the three dark red lamp discs sit on the colour texture (u, v from the bottom), and the one disc that is
// lit on the glow texture
const DISC = 176 / 1932;
const DISCS = [[380, 1580], [380, 1754], [556, 1754]].map(([x, y]) => [x / 1932, 1 - (y + 176) / 1932]);
const LIT = DISCS[2];
const discOf = tri => {
	const t = [0, 1].map(i => (tri[0].t[i] + tri[1].t[i] + tri[2].t[i]) / 3);
	return DISCS.find(d => t[0] >= d[0] && t[0] <= d[0] + DISC && t[1] >= d[1] && t[1] <= d[1] + DISC);
};

function obj(tris) {
	const groups = { body: [], lamp_l: [], lamp_r: [] };
	// the "out of order" board the model comes with hangs in front of the "caution" board: leave it off
	const stopped = tri => {
		const u = (tri[0].t[0] + tri[1].t[0] + tri[2].t[0]) / 3 * 1932, v = (1 - (tri[0].t[1] + tri[1].t[1] + tri[2].t[1]) / 3) * 1932;
		return u > 385 && u < 744 && v > 266 && v < 466;
	};
	for (const tri of tris.filter(t => !stopped(t))) {
		const m = middle(tri);
		// the flashing lamps are high up the post, one each side of it
		groups[discOf(tri) && m[1] > 1.5 ? (m[0] < 0 ? 'lamp_l' : 'lamp_r') : 'body'].push(tri);
	}
	// lamps face +z, the side the road traffic is
	const facing = [...groups.lamp_l, ...groups.lamp_r].reduce((sum, t) => sum + Math.sign(normal(t)[2]), 0);
	const turn = facing < 0 ? -1 : 1;
	for (const side of ['l', 'r']) {
		groups['glow_' + side] = groups['lamp_' + side].map(tri => {
			const disc = discOf(tri), flat = normal(tri), length = Math.hypot(...flat) || 1;
			return tri.map(c => ({ p: c.p.map((v, i) => v + flat[i] / length * 0.004), t: [c.t[0] - disc[0] + LIT[0], c.t[1] - disc[1] + LIT[1]] }));
		});
	}
	const lines = [];
	let n = 1;
	for (const [name, list] of Object.entries(groups)) {
		lines.push('o ' + name);
		for (const tri of list) {
			for (const corner of tri) {
				lines.push('v ' + (corner.p[0] * turn).toFixed(4) + ' ' + corner.p[1].toFixed(4) + ' ' + (corner.p[2] * turn).toFixed(4));
				lines.push('vt ' + corner.t[0].toFixed(5) + ' ' + corner.t[1].toFixed(5));
			}
			lines.push(`f ${n}/${n} ${n + 1}/${n + 1} ${n + 2}/${n + 2}`);
			n += 3;
		}
	}
	console.log('triangles: body', groups.body.length, 'lamps', groups.lamp_l.length, groups.lamp_r.length);
	return lines.join('\n') + '\n';
}

const crcTable = Array.from({ length: 256 }, (_, n) => { let c = n; for (let i = 0; i < 8; i++) c = c & 1 ? 0xEDB88320 ^ (c >>> 1) : c >>> 1; return c >>> 0; });
const crc = buffer => { let c = ~0; for (const byte of buffer) c = crcTable[(c ^ byte) & 255] ^ (c >>> 8); return (~c) >>> 0; };

/** A plain zip, entries deflated. */
function zip(entries) {
	const files = [], directory = [];
	let offset = 0;
	for (const [name, content] of entries) {
		const packed = zlib.deflateRawSync(content), label = Buffer.from(name);
		const header = Buffer.alloc(30);
		header.writeUInt32LE(0x04034b50, 0);
		header.writeUInt16LE(20, 4);
		header.writeUInt16LE(8, 8);
		header.writeUInt32LE(crc(content), 14);
		header.writeUInt32LE(packed.length, 18);
		header.writeUInt32LE(content.length, 22);
		header.writeUInt16LE(label.length, 26);
		files.push(header, label, packed);
		const record = Buffer.alloc(46);
		record.writeUInt32LE(0x02014b50, 0);
		record.writeUInt16LE(20, 4);
		record.writeUInt16LE(20, 6);
		header.copy(record, 10, 8, 30);
		record.writeUInt32LE(offset, 42);
		directory.push(record, label);
		offset += header.length + label.length + packed.length;
	}
	const size = directory.reduce((s, b) => s + b.length, 0);
	const end = Buffer.alloc(22);
	end.writeUInt32LE(0x06054b50, 0);
	end.writeUInt16LE(entries.length, 8);
	end.writeUInt16LE(entries.length, 10);
	end.writeUInt32LE(size, 12);
	end.writeUInt32LE(offset, 16);
	return Buffer.concat([...files, ...directory, end]);
}

const [from, to] = process.argv.slice(2);
if (!from || !to) {
	console.error('usage: node tools/crossing/build.js <unpacked folder> <out.zip>');
	process.exit(1);
}
const colour = find(from, n => /_Tex_.*\.png$/i.test(n))[0];
const glow = find(from, n => /_EMi_.*\.png$/i.test(n))[0];
const entries = [['textures/crossing/colour.png', fs.readFileSync(colour)], ['textures/crossing/glow.png', fs.readFileSync(glow)]];
for (const file of find(from, n => n.toLowerCase().endsWith('.fbx')).sort()) {
	const name = path.basename(file, '.fbx');
	const tris = triangles(file);
	// a file with nothing but lamp discs is one lamp head, not the whole alarm
	if (tris.every(discOf)) continue;
	entries.push(['models/' + name + '.obj', Buffer.from(obj(tris))]);
	entries.push(['json/ModelCrossing_' + name + '.json', Buffer.from(JSON.stringify({
		name, model: { modelFile: name + '.obj', textures: [['default', 'textures/crossing/colour.png']] },
		lightTexture: 'textures/crossing/glow.png'
	}, null, '\t'))]);
}
fs.writeFileSync(to, zip(entries));
console.log('wrote', to);
