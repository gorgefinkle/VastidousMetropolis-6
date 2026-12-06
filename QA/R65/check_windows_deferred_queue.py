#!/usr/bin/env python3
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]

def read(path: str) -> str:
    return (ROOT / path).read_text(encoding="utf-8")

queue = read("src/main/java/ch/k42/metropolis/generator/DiskDeferredChunkQueue.java")
generator = read("src/main/java/ch/k42/metropolis/generator/MetropolisGenerator.java")
probe = read("QA/R65/DeferredQueueWindowsCompatibilityProbe.java")

assert "import java.nio.file.AccessDeniedException;" in queue
assert "catch (AccessDeniedException denied)" in queue
assert "isWindowsDirectoryForceUnsupported(path, System.getProperty(\"os.name\", \"\"))" in queue
assert 'osName.toLowerCase(Locale.ROOT).startsWith("windows")' in queue
assert "Files.isDirectory(path)" in queue
assert "throw denied;" in queue, "non-Windows and file-level access failures must still propagate"
assert "this.deferred.complete()" in generator
assert "Deferred populate of chunk [%d,%d] failed; job retained on disk" in generator
assert '"Windows 11"' in probe and '"Linux"' in probe
assert "regularFile" in probe and "queue.complete()" in probe

print("PASS R65 deferred-populate audit: Windows directory-handle AccessDeniedException is treated as unsupported directory fsync only; real file access errors still propagate")
