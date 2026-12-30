"""Every Vulkan command that the renderer records has to be known to DrawWriter, or it would overtake the others."""
import pathlib, re, sys

core = pathlib.Path(sys.argv[1])
handles = (core / "externals/vulkan-headers/include/vulkan/vulkan_handles.hpp").read_text()
start = [m.start() for m in re.finditer(r"\n  class CommandBuffer\n", handles)][-1]
body = handles[start:]
body = body[: body.index("\n  };")]
names = set(re.findall(r"\b([a-z]\w+)\(", body)) - {"exchange", "defined", "operator", "noexcept", "sizeof"}
writer = (core / "src/video_core/renderer_vulkan/draw_writer.cpp").read_text()
known = {n[5].lower() + n[6:] for n in re.findall(r"(?:SIMPLE|OWN)\((vkCmd\w+)", writer)} | {"begin", "end", "reset"}
used = {}
for folder in ("video_core", "platform", "imgui"):
    for file in (core / "src" / folder).rglob("*"):
        # Dear ImGui draws with command buffers of its own.
        if file.suffix not in (".cpp", ".h") or file.name == "imgui_impl_vulkan.cpp":
            continue
        for buffer, name in re.findall(r"(\w*cmd\w*|\w*command_buffer\w*|CommandBuffer\(\))\s*(?:\.|->)\s*(\w+)\(", file.read_text(errors="replace")):
            if name in names:
                used.setdefault(name, file.name)
missing = {n: f for n, f in used.items() if n not in known}
print("CHECK", "FAIL" if missing or len(used) < 40 else "PASS", f"second drawing thread knows all {len(used)} commands", missing or "")
sys.exit(bool(missing) or len(used) < 40)
