// The small part of the RTM script API that vehicle scripts use. This runs in an
// interpreter without any access to Java: scripts can only fill the lists below.
var __draws = [], __sounds = [], __stack = [], __maps = {}, __state = null, __pass = 0, __full = false;
var __m = [1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0];

function __multiply(b) {
	var a = __m, r = [];
	for (var row = 0; row < 3; row++) {
		for (var col = 0; col < 4; col++) {
			r[row * 4 + col] = a[row * 4] * b[col] + a[row * 4 + 1] * b[4 + col] + a[row * 4 + 2] * b[8 + col]
				+ (col === 3 ? a[row * 4 + 3] : 0);
		}
	}
	__m = r;
}

var GL11 = {
	glPushMatrix: function () { if (__stack.length < 64) { __stack.push(__m.slice()); } },
	glPopMatrix: function () { if (__stack.length > 0) { __m = __stack.pop(); } },
	glTranslatef: function (x, y, z) { __multiply([1, 0, 0, x, 0, 1, 0, y, 0, 0, 1, z]); },
	glScalef: function (x, y, z) { __multiply([x, 0, 0, 0, 0, y, 0, 0, 0, 0, z, 0]); },
	glRotatef: function (angle, x, y, z) {
		var n = Math.sqrt(x * x + y * y + z * z) || 1;
		x /= n; y /= n; z /= n;
		var r = angle * Math.PI / 180, c = Math.cos(r), s = Math.sin(r), t = 1 - c;
		__multiply([t * x * x + c, t * x * y - s * z, t * x * z + s * y, 0,
			t * x * y + s * z, t * y * y + c, t * y * z - s * x, 0,
			t * x * z - s * y, t * y * z + s * x, t * z * z + c, 0]);
	},
	glColor4f: function () {}, glColor3f: function () {}, glEnable: function () {}, glDisable: function () {},
	glBlendFunc: function () {}, glDepthMask: function () {}, glAlphaFunc: function () {}
};
var GLHelper = {
	disableLighting: function () { __full = true; },
	enableLighting: function () { __full = false; },
	setLightmapMaxBrightness: function () { __full = true; },
	setBrightness: function (v) { if (v >= 200) { __full = true; } }
};

function Parts() { this.names = Array.prototype.slice.call(arguments); }
Parts.prototype.containsName = function (name) { return this.names.indexOf(name) >= 0; };
Parts.prototype.render = function () {
	if (__draws.length < 2000) {
		__draws.push({ names: this.names, matrix: __m.slice(), full: __full, pass: __pass });
	}
};

var renderer = {
	registerParts: function (parts) { return parts; },
	getTick: function () { return __state.tick; },
	getWheelRotationR: function () { return 0; },
	getWheelRotationL: function () { return 0; },
	isSwitchRail: function () { return false; },
	renderStaticParts: function () {},
	currentMatId: 0,
	sigmoid: function (x) { x = Math.max(0, Math.min(1, x)); return x * x * (3 - 2 * x); },
	// machines: how far the gate has moved, and turning about a point
	getMovingCount: function () { return __state.data[15] || 0; },
	rotate: function (angle, axis, x, y, z) {
		GL11.glTranslatef(x, y, z);
		GL11.glRotatef(angle, axis === 'X' ? 1 : 0, axis === 'Y' ? 1 : 0, axis === 'Z' ? 1 : 0);
		GL11.glTranslatef(-x, -y, -z);
	}
};
var RTMCore = { VERSION: "1.7.10" };
// drawing helpers of the original mod: the custom quads some scripts paint (LED panels) are left out
var __tex = "", __q = null, __seen = {};
var __tessellator = { startDrawingQuads: function () { __q = []; }, startDrawing: function () { __q = []; },
	addVertexWithUV: function (x, y, z, u, v) { if (__q) { __q.push(x, y, z, u, v); } },
	addVertex: function () {}, setColorRGBA: function () {}, setColorRGBA_F: function () {}, setColorRGBA_I: function () {},
	setColorOpaque_F: function () {}, setBrightness: function () {}, setNormal: function () {},
	// the quads a script paints itself (destination signs): kept, with the texture bound at the time
	draw: function () {
		if (__q && __q.length >= 20 && __draws.length < 1900) {
			var key = __tex + ":" + __q.slice(0, 20).join(",");
			if (!__seen[key]) {
				__seen[key] = true;
				__draws.push({ names: ["@quad", __tex].concat(__q.slice(0, 20).map(String)), matrix: __m.slice(), full: true, pass: __pass });
			}
		}
		__q = null;
	} };
var NGTTessellator = { instance: __tessellator };
var NGTUtilClient = { bindTexture: function (rl) { __tex = rl && rl.path ? String(rl.path) : ""; }, getMinecraft: function () { return { field_71071_by: null, field_71439_g: null }; } };
var NGTUtil = { getClientPlayer: function () { return null; }, getField: function () { return null; } };
// scripts name this class only to reach into the original mod's own sounds, which are not here
var SoundUpdaterTrain = {};
var notch = null;
function ResourceLocation(domain, path) { this.domain = domain; this.path = path === undefined ? domain : path; }
function Vector3f(x, y, z) { this.x = x || 0; this.y = y || 0; this.z = z || 0; }
Vector3f.prototype.set = function (x, y, z) { this.x = x; this.y = y; this.z = z; return this; };
Vector3f.prototype.length = function () { return Math.sqrt(this.x * this.x + this.y * this.y + this.z * this.z); };
Vector3f.prototype.lengthSquared = function () { return this.x * this.x + this.y * this.y + this.z * this.z; };
Vector3f.prototype.normalise = function () { var l = this.length() || 1; this.x /= l; this.y /= l; this.z /= l; return this; };
Vector3f.add = function (a, b) { return new Vector3f(a.x + b.x, a.y + b.y, a.z + b.z); };
Vector3f.sub = function (a, b) { return new Vector3f(a.x - b.x, a.y - b.y, a.z - b.z); };
Vector3f.dot = function (a, b) { return a.x * b.x + a.y * b.y + a.z * b.z; };
Vector3f.prototype.getX = function () { return this.x; };
Vector3f.prototype.getY = function () { return this.y; };
Vector3f.prototype.getZ = function () { return this.z; };
var ModelObj = { textures: [] };
for (var __i = 0; __i < 32; __i++) { ModelObj.textures.push({ material: { texture: null } }); }
Vector3f.cross = function (a, b) { return new Vector3f(a.y * b.z - a.z * b.y, a.z * b.x - a.x * b.z, a.x * b.y - a.y * b.x); };
String.prototype.contains = function (part) { return this.indexOf(part) >= 0; };
var TrainState = { getStateType: function (id) { return id; } };
var Packages = {
	org: { lwjgl: { opengl: {} } },
	jp: { ngt: {
		rtm: { render: {}, util: {}, sound: {}, entity: { train: { util: {} } } },
		ngtlib: { util: {}, renderer: {}, io: {}, math: {} }
	} }
};
function importPackage() {}
function __package(path) {
	var node = Packages, parts = path.split('.');
	for (var i = 0; i < parts.length; i++) {
		if (parts[i].length === 0) { continue; }
		if (node[parts[i]] === undefined) { node[parts[i]] = {}; }
		node = node[parts[i]];
	}
}

function __dataMap(id) {
	var values = __maps[id] || (__maps[id] = {});
	function get(fallback) { return function (k) { return values.hasOwnProperty(k) ? values[k] : fallback; }; }
	function set(k, v) { values[k] = v; }
	return {
		getInt: get(0), setInt: set, getDouble: get(0), setDouble: set,
		getBoolean: get(false), setBoolean: set, getString: get(""), setString: set
	};
}

function __signalConfig() {
	var c = __state.config || [0, 0, 0, 0];
	return { offset: [0, 0, 0], modelPartsBody: { pos: [c[0] || 0, c[1] || 0, c[2] || 0] }, getName: function () { return ""; } };
}

function __modelObj() {
	var textures = [];
	for (var i = 0; i < 32; i++) { textures.push({ material: { texture: null } }); }
	return { textures: textures };
}

function __modelSet(name) {
	var cfg = { getName: function () { return name; }, name: name, offset: [0, 0, 0], modelPartsBody: { pos: [0, 0, 0] } };
	return { getConfig: function () { return cfg; }, config: cfg };
}

function __bogie() {
	return { rotationYaw: 0, rotationPitch: 0, prevRotationYaw: 0, prevRotationPitch: 0, field_70177_z: 0, field_70125_t: 0,
		motionX: 0, motionY: 0, motionZ: 0, getSpeed: function () { return __state.speed / 72; } };
}

function __entity() {
	var map = __dataMap(__state.id);
	var read = function (id) { return __state.data[id] || 0; };
	// the mod's horn key, passed on as the pack's own
	map.setBoolean("isPushHorn", !!read(18));
	var self;
	var panto = read(6) ? 40 : 0;
	self = {
		pantograph_F: panto, pantograph_B: panto, complessorActive: false,
		// how far each side's doors have slid, 0 to 60 as in RTM; air pressures for the cab gauges
		doorMoveR: read(16), doorMoveL: read(17), brakeAirCount: 2880, brakeCount: 0,
		// the car's own heading: scripts turn the bogies by the difference to theirs, so both are 0
		rotationYaw: 0, rotationPitch: 0, field_70177_z: 0, field_70125_t: 0,
		isControlCar: function () { return !!read(13); },
		getBogie: function () { return __bogie(); },
		func_145782_y: function () { return __state.id; },
		func_184187_bx: function () { return null; },
		field_70170_p: { field_73004_o: 0, field_73017_q: 0 },
		getRotation: function () { return (__state.config && __state.config[3]) || 0; },
		getBlockDirection: function () { return 0; },
		getSignal: function () { return read(14); },
		modelSet: { getConfig: function () { return __signalConfig(); } },
		train: null,
		getResourceState: function () { return { getDataMap: function () { return map; } }; },
		getTrainStateData: read,
		getVehicleState: read,
		getNotch: function () { return __state.notch; },
		getSpeed: function () { return __state.speed / 72; },
		getFormation: function () { return { size: function () { return 4; }, get: function () { return { train: self }; }, getNotch: function () { return __state.notch; } }; },
		getEntityId: function () { return __state.id; },
		inTunnel: function () { return false; }
	};
	self.train = self;
	return self;
}

function __reset() {
	__draws = []; __sounds = []; __stack = []; __full = false;
	__m = [1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0];
}

function __frame(state) {
	__state = state;
	__reset();
	var entity = __entity();
	// pass 2 is the lit pass of machines; cars light their lamps in passes 3 and 4
	__seen = {};
	for (__pass = 0; __pass <= 4; __pass++) {
		__m = [1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0];
		__full = false;
		render(entity, __pass, 0);
	}
	return __draws;
}

function __sound(state) {
	__state = state;
	__reset();
	var entity = __entity();
	onUpdate({
		getEntity: function () { return entity; },
		getSpeed: function () { return state.speed; },
		getNotch: function () { return state.notch; },
		inTunnel: function () { return false; },
		isComplessorActive: function () { return false; },
		playSound: function (domain, name, volume, pitch, loop) {
			// the four-argument form of the original mod keeps the sound going
			if (loop === undefined) { loop = true; }
			if (__sounds.length < 200) {
				__sounds.push({ stop: false, sound: domain + ":" + name, volume: volume, pitch: pitch, loop: !!loop });
			}
		},
		stopSound: function (domain, name) {
			if (__sounds.length < 200) {
				__sounds.push({ stop: true, sound: domain + ":" + name, volume: 0, pitch: 1, loop: false });
			}
		}
	});
	return __sounds;
}

function __forget(id) { delete __maps[id]; }
