"""Generate a link-only OpenCL library. Never include it in the APK."""
import re
import sys
from pathlib import Path

header = Path(sys.argv[1]).read_text(encoding="utf-8")
names = sorted(set(re.findall(r"CL_API_CALL\s+(cl[A-Za-z0-9_]+)\s*\(", header)))
if len(names) < 50:
    raise RuntimeError("Could not find OpenCL declarations")
Path(sys.argv[2]).write_text(
    "\n".join(f"void {name}(void) {{}}" for name in names) + "\n",
    encoding="utf-8",
)
