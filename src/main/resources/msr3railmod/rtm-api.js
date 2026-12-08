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
	setLightmapMaxBrightness: function () { __full = true; }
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
	isSwitchRail: function () { return false; },
	renderStaticParts: function () {},
	// machines: how far the gate has moved, and turning about a point
	getMovingCount: function () { return __state.data[15] || 0; },
	rotate: function (angle, axis, x, y, z) {
		GL11.glTranslatef(x, y, z);
		GL11.glRotatef(angle, axis === 'X' ? 1 : 0, axis === 'Y' ? 1 : 0, axis === 'Z' ? 1 : 0);
		GL11.glTranslatef(-x, -y, -z);
	}
};
var RTMCore = { VERSION: "1.7.10" };
var TrainState = { getStateType: function (id) { return id; } };
var Packages = {
	org: { lwjgl: { opengl: {} } },
	jp: { ngt: {
		rtm: { render: {}, util: {}, sound: {}, entity: { train: { util: {} } } },
		ngtlib: { util: {}, renderer: {}, io: {}, math: {} }
	} }
};
function importPackage() {}

function __dataMap(id) {
	var values = __maps[id] || (__maps[id] = {});
	function get(fallback) { return function (k) { return values.hasOwnProperty(k) ? values[k] : fallback; }; }
	function set(k, v) { values[k] = v; }
	return {
		getInt: get(0), setInt: set, getDouble: get(0), setDouble: set,
		getBoolean: get(false), setBoolean: set, getString: get(""), setString: set
	};
}

function __entity() {
	var map = __dataMap(__state.id);
	var read = function (id) { return __state.data[id] || 0; };
	return {
		getResourceState: function () { return { getDataMap: function () { return map; } }; },
		getTrainStateData: read,
		getVehicleState: read,
		getNotch: function () { return __state.notch; },
		getSpeed: function () { return __state.speed / 72; },
		getFormation: function () { return {}; },
		getEntityId: function () { return __state.id; }
	};
}

function __reset() {
	__draws = []; __sounds = []; __stack = []; __full = false;
	__m = [1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0];
}

function __frame(state) {
	__state = state;
	__reset();
	var entity = __entity();
	// pass 2 is the lit pass of machines
	for (__pass = 0; __pass <= 2; __pass++) {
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
		playSound: function (domain, name, volume, pitch, loop) {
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
