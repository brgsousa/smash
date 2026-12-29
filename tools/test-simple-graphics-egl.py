"""Compile and render both graphics profiles in Mesa GLES2.

From repository root, first use LightingRegression to export assets. Then:
    python tools/test-simple-graphics-egl.py /tmp/material-assets /tmp/frames

Tests shader compatibility, 3D scene appearance and repeated shader selection;
does not measure an actual phone or execute Android's GLSurfaceView lifecycle.
"""
import ast
import ctypes as C
import re
import runpy
import time
from pathlib import Path

# Re-use the same GLES2 context and real game meshes from the existing test.
s = runpy.run_path("tools/test-lighting-egl.py")
# The existing frame/draw functions use the shader variables in their globals.
shared = s["frame"].__globals__
source = Path("app/src/main/java/com/bruno/smash/ArenaGL.java").read_text()
fragment = source.split("String SIMPLE_FRAGMENT =", 1)[1].split('";', 1)[0] + '"'
fragment = "".join(ast.literal_eval(q) for q in re.findall(r'"(?:[^"\\]|\\.)*"', fragment))
p = s["g"]("glCreateProgram", s["U"])()
for shader in (s["shader"](0x8b31, s["getshader"]("VERTEX")), s["shader"](0x8b30, fragment)):
    s["g"]("glAttachShader", None, s["U"], s["U"])(p, shader)
s["g"]("glLinkProgram", None, s["U"])(p)
ok = s["I"]()
s["g"]("glGetProgramiv", None, s["U"], s["U"], C.POINTER(s["I"]))(p, 0x8b82, C.byref(ok))
log = C.create_string_buffer(4096)
s["g"]("glGetProgramInfoLog", None, s["U"], s["I"], C.POINTER(s["I"]), s["V"])(p, 4096, None, log)
assert ok.value, log.value
# No material/reflection texture lookup in the simple program.
assert s["u"](p, "uSurface") == s["u"](p, "uReflection") == -1

advanced = shared["main"]
advanced_locs = shared["loc"]
simple_locs = [s["a"](p, x) for x in ("aPosition", "aNormal", "aColor")]
assert all(i >= 0 for i in simple_locs)

def select(program, locations):
    shared["main"], shared["loc"] = program, locations

select(p, simple_locs)
s["frame"](.5, False)
simple = s["capture"]("simple-37")
assert s["np"].std(simple[:, :, :3]) > 15, "Simple 3D scene is not visible"
select(advanced, advanced_locs)
s["frame"](.5)
adv = s["capture"]("advanced-37")
assert s["np"].mean(s["np"].abs(simple.astype(float) - adv.astype(float))) > 1
select(p, simple_locs)
s["frame"](.5, False)
again = s["capture"]("simple-again-37")
assert s["np"].array_equal(simple, again), "Simple render changed after switching back"
select(advanced, advanced_locs)
s["frame"](.5)
assert s["np"].array_equal(adv, s["capture"]("advanced-again-37")), "Advanced render changed after switching back"

select(p, simple_locs)
start = time.monotonic()
for i in range(25):
    s["frame"](i * .05, False)
s["g"]("glFinish", None)()
print("OK - simple/advanced shader switches, %.1f FPS simple software (not Android)" % (25 / (time.monotonic() - start)))
