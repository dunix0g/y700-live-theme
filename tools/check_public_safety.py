#!/usr/bin/env python3
"""Public-repository safety gate: blocks large raster art, key material, and sensitive strings."""

from __future__ import annotations

import os
import re
import subprocess
import sys
from pathlib import Path

MAX_IMAGE_BYTES = 32 * 1024
IMAGE_EXTS = {".jpg", ".jpeg", ".png", ".webp", ".gif", ".bmp", ".tif", ".tiff"}
FORBIDDEN_EXTS = {".keystore", ".jks", ".p12", ".pfx", ".pem", ".key", ".der"}
BINARY_SKIP_EXTS = IMAGE_EXTS | {".apk", ".aab", ".jar", ".zip", ".gz", ".xz", ".woff", ".woff2", ".ttf", ".otf", ".ico"}

EMAIL_RE = re.compile(r"\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b")
PRIVATE_IP_RE = re.compile(
    r"\b(?:10\.\d{1,3}\.\d{1,3}\.\d{1,3}"
    r"|192\.168\.\d{1,3}\.\d{1,3}"
    r"|172\.(?:1[6-9]|2\d|3[01])\.\d{1,3}\.\d{1,3}"
    r"|100\.(?:6[4-9]|[7-9]\d|1[01]\d|12[0-7])\.\d{1,3}\.\d{1,3})\b"
)
SECRET_RE = re.compile(
    r"(?:\bgh[pousr]_[A-Za-z0-9_]{20,}\b"
    r"|\bsk-[A-Za-z0-9_-]{20,}\b"
    r"|Bearer\s+[A-Za-z0-9._~+/-]{20,}"
    r"|#t=[A-Za-z0-9._-]{8,}"
    r"|-----BEGIN [A-Z0-9 ]*PRIVATE KEY-----)"
)


def _candidate_files(root: Path) -> list[Path]:
    git_dir = root / ".git"
    if git_dir.exists():
        proc = subprocess.run(
            ["git", "-C", str(root), "ls-files", "--cached", "--others", "--exclude-standard", "-z"],
            capture_output=True,
            check=False,
        )
        if proc.returncode == 0:
            raw = proc.stdout.decode("utf-8", errors="replace")
            files = []
            for rel in raw.split("\0"):
                if not rel:
                    continue
                p = root / rel
                if p.is_file():
                    files.append(p)
            return files

    ignored_dirs = {".git", "packs-private", "dist", "state", "__pycache__", ".gradle", "build"}
    files = []
    for dirpath, dirnames, filenames in os.walk(root):
        dirnames[:] = [d for d in dirnames if d not in ignored_dirs]
        for fname in filenames:
            p = Path(dirpath) / fname
            if p.is_file():
                files.append(p)
    return files


def scan_repo(root_dir: str | Path) -> list[str]:
    root = Path(root_dir).resolve()
    violations: list[str] = []
    self_path = Path(__file__).resolve()

    for path in _candidate_files(root):
        rel = path.relative_to(root).as_posix()
        ext = path.suffix.lower()

        if rel.startswith("packs-private/") or rel.startswith("dist/") or rel.startswith("state/"):
            violations.append(f"tracked private/runtime path: {rel}")
            continue

        if ext in FORBIDDEN_EXTS:
            violations.append(f"forbidden key/credential file: {rel}")
            continue

        size = path.stat().st_size
        if ext in IMAGE_EXTS and size > MAX_IMAGE_BYTES:
            violations.append(f"large raster image ({size} bytes > {MAX_IMAGE_BYTES}): {rel}")
            continue

        if ext in BINARY_SKIP_EXTS:
            continue

        if path.resolve() == self_path:
            continue

        try:
            text = path.read_text(encoding="utf-8")
        except UnicodeDecodeError:
            continue

        for lineno, line in enumerate(text.splitlines(), 1):
            if EMAIL_RE.search(line):
                violations.append(f"email address detected in {rel}:{lineno}")
            if PRIVATE_IP_RE.search(line):
                violations.append(f"private/Tailscale IP detected in {rel}:{lineno}")
            if SECRET_RE.search(line):
                violations.append(f"secret/token pattern detected in {rel}:{lineno}")

    return violations


def main(argv: list[str]) -> int:
    root = Path(argv[1]) if len(argv) > 1 else Path(__file__).resolve().parent.parent
    violations = scan_repo(root)
    if violations:
        for item in violations:
            print(f"[SAFETY FAIL] {item}", file=sys.stderr)
        return 1
    print(f"[SAFETY OK] {root} passed public repository checks.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv))
