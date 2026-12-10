// Reads the parts of a binary FBX file that a static mesh needs: nodes with their properties.
const zlib = require('zlib');

function parse(data) {
	if (data.toString('latin1', 0, 20) !== 'Kaydara FBX Binary  ') throw new Error('not a binary FBX file');
	const version = data.readUInt32LE(23);
	const wide = version >= 7500;
	const word = at => wide ? Number(data.readBigUInt64LE(at)) : data.readUInt32LE(at);
	const size = wide ? 8 : 4;
	function property(at) {
		const type = String.fromCharCode(data[at]);
		at++;
		if (type === 'Y') return [data.readInt16LE(at), at + 2];
		if (type === 'C') return [data[at], at + 1];
		if (type === 'I') return [data.readInt32LE(at), at + 4];
		if (type === 'F') return [data.readFloatLE(at), at + 4];
		if (type === 'D') return [data.readDoubleLE(at), at + 8];
		if (type === 'L') return [Number(data.readBigInt64LE(at)), at + 8];
		if (type === 'S' || type === 'R') {
			const n = data.readUInt32LE(at);
			return [data.toString('utf8', at + 4, at + 4 + n), at + 4 + n];
		}
		const count = data.readUInt32LE(at), encoding = data.readUInt32LE(at + 4), packed = data.readUInt32LE(at + 8);
		let raw = data.subarray(at + 12, at + 12 + packed);
		if (encoding === 1) raw = zlib.inflateSync(raw);
		const width = { f: 4, d: 8, l: 8, i: 4, b: 1 }[type];
		if (!width) throw new Error('unknown property type ' + type);
		const values = new Array(count);
		for (let i = 0; i < count; i++) {
			values[i] = type === 'f' ? raw.readFloatLE(i * 4) : type === 'd' ? raw.readDoubleLE(i * 8)
				: type === 'i' ? raw.readInt32LE(i * 4) : type === 'l' ? Number(raw.readBigInt64LE(i * 8)) : raw[i];
		}
		return [values, at + 12 + packed];
	}
	function node(at) {
		const end = word(at), count = word(at + size), nameLength = data[at + 3 * size];
		if (end === 0) return [null, at + 3 * size + 1];
		let p = at + 3 * size + 1;
		const result = { name: data.toString('latin1', p, p + nameLength), props: [], children: [] };
		p += nameLength;
		for (let i = 0; i < count; i++) {
			const [value, next] = property(p);
			result.props.push(value);
			p = next;
		}
		while (p < end) {
			const [child, next] = node(p);
			p = next;
			if (!child) break;
			result.children.push(child);
		}
		return [result, end];
	}
	const roots = [];
	for (let at = 27; at < data.length;) {
		const [n, next] = node(at);
		if (!n) break;
		roots.push(n);
		at = next;
	}
	return { name: '', props: [], children: roots };
}

const child = (n, name) => n && n.children.find(c => c.name === name);
const all = (n, name) => n ? n.children.filter(c => c.name === name) : [];

module.exports = { parse, child, all };
