#!/usr/bin/env python3
"""Loopback-only HTTP bridge and launcher icon reload coordinator for Y700 Live Theme."""

from __future__ import annotations

import argparse
import hashlib
import json
import mimetypes
import os
import re
import signal
import subprocess
import sys
import threading
import time
from dataclasses import dataclass
from datetime import datetime, timezone
from http import HTTPStatus
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from typing import Any, Callable
from urllib.parse import unquote, urlsplit

SERVICE_NAME = "y700-live-bridge"
DEFAULT_HOST = "127.0.0.1"
DEFAULT_PORT = 47700
ALLOWED_HOSTS = ("127.0.0.1", "::1", "localhost")
MAX_POST_BYTES = 4096

CTL_BIN = "/usr/local/bin/y700-ctl"
CMD_APP_FOCUS = (CTL_BIN, "app-focus")
CMD_RELOAD_LAUNCHER = (CTL_BIN, "ztool-reload-ui", "launcher-icons")
RELOAD_TIMEOUT_SEC = 30.0
APP_FOCUS_TIMEOUT_SEC = 10.0

ALLOWED_FOCUS_PKGS = frozenset({"com.zui.launcher", "local.y700.livetheme"})
HEX_COLOR_RE = re.compile(r"^#[0-9A-Fa-f]{6}$")

# Defensive log redaction patterns (aligned with public safety gate)
_LOG_EMAIL_RE = re.compile(r"\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b")
_LOG_SECRET_RE = re.compile(
    r"(?:\bgh[pousr]_[A-Za-z0-9_]{20,}\b|\bsk-[A-Za-z0-9_-]{20,}\b|Bearer\s+[A-Za-z0-9._~+/-]{20,})"
)

mimetypes.add_type("application/javascript; charset=utf-8", ".js")
mimetypes.add_type("application/javascript; charset=utf-8", ".mjs")
mimetypes.add_type("text/css; charset=utf-8", ".css")
mimetypes.add_type("text/html; charset=utf-8", ".html")
mimetypes.add_type("application/json; charset=utf-8", ".json")
mimetypes.add_type("image/webp", ".webp")
mimetypes.add_type("image/svg+xml", ".svg")


def validate_bind_host(host: str) -> str:
    """Reject any non-loopback bind host immediately."""
    if host not in ALLOWED_HOSTS:
        raise ValueError(
            f"Refusing non-loopback bind host {host!r}; allowed hosts: {', '.join(ALLOWED_HOSTS)}"
        )
    return host


def normalize_hex_color(value: Any) -> str | None:
    if not isinstance(value, str):
        return None
    normalized = value.strip().upper()
    if HEX_COLOR_RE.match(normalized):
        return normalized
    return None


def sanitize_log_line(message: str) -> str:
    cleaned = message.replace("\r", " ").replace("\n", " ").strip()
    cleaned = _LOG_EMAIL_RE.sub("[redacted-email]", cleaned)
    cleaned = _LOG_SECRET_RE.sub("[redacted-secret]", cleaned)
    return cleaned


class BridgeLogger:
    """Thread-safe sanitized file logger (never records HTTP request headers)."""

    def __init__(self, log_file: Path | None) -> None:
        self._log_file = log_file
        self._lock = threading.Lock()
        if self._log_file is not None:
            self._log_file.parent.mkdir(parents=True, exist_ok=True)

    def info(self, message: str) -> None:
        if self._log_file is None:
            return
        ts = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
        line = f"{ts} {sanitize_log_line(message)}\n"
        with self._lock:
            try:
                with self._log_file.open("a", encoding="utf-8") as fp:
                    fp.write(line)
            except OSError:
                pass


@dataclass(frozen=True)
class CtlResult:
    returncode: int
    stdout: str
    stderr: str


def default_ctl_runner(argv: list[str], timeout: float = RELOAD_TIMEOUT_SEC) -> CtlResult:
    proc = subprocess.run(
        list(argv),
        capture_output=True,
        text=True,
        timeout=timeout,
        check=False,
    )
    return CtlResult(proc.returncode, proc.stdout or "", proc.stderr or "")


def _coerce_ctl_result(raw: Any) -> CtlResult:
    if isinstance(raw, CtlResult):
        return raw
    if isinstance(raw, subprocess.CompletedProcess):
        return CtlResult(
            int(raw.returncode),
            str(raw.stdout or ""),
            str(raw.stderr or ""),
        )
    if isinstance(raw, tuple) and len(raw) == 3:
        return CtlResult(int(raw[0]), str(raw[1] or ""), str(raw[2] or ""))
    if isinstance(raw, dict):
        return CtlResult(
            int(raw.get("returncode", 1)),
            str(raw.get("stdout", "")),
            str(raw.get("stderr", "")),
        )
    raise TypeError(f"Unsupported ctl_runner return type: {type(raw).__name__}")


def parse_app_focus(stdout: str) -> tuple[bool | None, str | None]:
    """Parse keyguard_showing and focus_pkg from `y700-ctl app-focus` output."""
    text = stdout.strip()
    if not text:
        return None, None

    if text.startswith("{"):
        try:
            obj = json.loads(text)
        except json.JSONDecodeError:
            obj = None
        if isinstance(obj, dict):
            kg_raw = obj.get("keyguard_showing")
            kg: bool | None = None
            if isinstance(kg_raw, bool):
                kg = kg_raw
            elif isinstance(kg_raw, str):
                low = kg_raw.strip().lower()
                if low in ("true", "1", "yes"):
                    kg = True
                elif low in ("false", "0", "no"):
                    kg = False
            pkg_raw = obj.get("focus_pkg") or obj.get("package")
            pkg: str | None = None
            if isinstance(pkg_raw, str) and pkg_raw.strip():
                pkg = pkg_raw.strip().split("/", 1)[0]
            return kg, pkg

    keyguard: bool | None = None
    focus_pkg: str | None = None
    for raw_line in text.splitlines():
        line = raw_line.strip()
        if not line:
            continue
        sep_idx = -1
        for sep in ("=", ":"):
            idx = line.find(sep)
            if idx > 0 and (sep_idx == -1 or idx < sep_idx):
                sep_idx = idx
        if sep_idx == -1:
            continue
        key = line[:sep_idx].strip().lower()
        val = line[sep_idx + 1 :].strip()
        if key in ("keyguard_showing", "keyguard"):
            low = val.lower()
            if low in ("true", "1", "yes"):
                keyguard = True
            elif low in ("false", "0", "no"):
                keyguard = False
        elif key in ("focus_pkg", "package", "pkg", "top_pkg"):
            if val:
                focus_pkg = val.split("/", 1)[0]
    return keyguard, focus_pkg


class IconReloadCoordinator:
    """Debounced, rate-limited, foreground-safe launcher icon reload coordinator."""

    def __init__(
        self,
        *,
        clock: Callable[[], float] = time.monotonic,
        ctl_runner: Callable[[list[str], float], Any] | None = None,
        debounce_sec: float = 4.5,
        manual_cooldown_sec: float = 10.0,
        auto_cooldown_sec: float = 300.0,
        focus_retry_sec: float = 10.0,
        logger: Callable[[str], None] | None = None,
    ) -> None:
        self._clock = clock
        self._ctl_runner = ctl_runner or default_ctl_runner
        self._debounce_sec = float(debounce_sec)
        self._manual_cooldown_sec = float(manual_cooldown_sec)
        self._auto_cooldown_sec = float(auto_cooldown_sec)
        self._focus_retry_sec = float(focus_retry_sec)
        self._log = logger or (lambda _msg: None)

        self._lock = threading.Lock()
        self._exec_lock = threading.Lock()
        self._timer: threading.Timer | None = None
        self._retry_timer: threading.Timer | None = None
        self._debounce_seq = 0
        self._closed = False

        self._last_reloaded_color: str | None = None
        self._last_dark_theme: bool | None = None
        self._last_reload_at: float | None = None
        self._last_event_color: str | None = None
        self._pending_reload = False
        self._pending_color: str | None = None
        self._pending_dark_theme: bool | None = None
        self._pending_manual = False
        self._last_reason = "idle"
        self._reload_count = 0
        self._last_focus_pkg: str | None = None
        self._last_keyguard_showing: bool | None = None

    def get_state(self) -> dict[str, Any]:
        with self._lock:
            return {
                "last_reloaded_color": self._last_reloaded_color,
                "last_reload_at": self._last_reload_at,
                "last_event_color": self._last_event_color,
                "pending_reload": self._pending_reload,
                "pending_color": self._pending_color,
                "last_reason": self._last_reason,
                "reload_count": self._reload_count,
                "last_focus_pkg": self._last_focus_pkg,
                "last_keyguard_showing": self._last_keyguard_showing,
            }

    def _schedule_retry_locked(self, delay_sec: float) -> None:
        if self._retry_timer is not None:
            self._retry_timer.cancel()
            self._retry_timer = None
        if self._closed:
            return
        timer = threading.Timer(max(float(delay_sec), 0.05), self._on_retry_fire)
        timer.daemon = True
        self._retry_timer = timer
        timer.start()

    def _on_retry_fire(self) -> None:
        with self._lock:
            self._retry_timer = None
            if self._closed or not self._pending_reload or not self._pending_color:
                return
            pending_color = self._pending_color
            pending_manual = self._pending_manual
            pending_dark = self._pending_dark_theme
        self._evaluate_reload(primary=pending_color, manual=pending_manual, dark_theme=pending_dark)

    def on_transition_done(self, event: dict[str, Any]) -> dict[str, Any]:
        monet = event.get("monet") if isinstance(event.get("monet"), dict) else {}
        primary = normalize_hex_color(monet.get("seed") or event.get("primary"))
        manual = bool(event.get("manual", False))
        dark_raw = event.get("dark_theme")
        dark_theme = dark_raw if isinstance(dark_raw, bool) else None

        with self._lock:
            if self._closed:
                return self._state_unlocked()
            if primary is None:
                self._last_reason = "invalid_color"
                return self._state_unlocked()

            self._last_event_color = primary
            if self._timer is not None:
                self._timer.cancel()
                self._timer = None
            if self._retry_timer is not None:
                self._retry_timer.cancel()
                self._retry_timer = None
            self._debounce_seq += 1
            seq = self._debounce_seq
            self._last_reason = "debouncing"

            if self._debounce_sec > 0.0:
                timer = threading.Timer(
                    self._debounce_sec,
                    self._on_debounce_fire,
                    args=(seq, primary, manual, dark_theme),
                )
                timer.daemon = True
                self._timer = timer
                timer.start()
                return self._state_unlocked()

        # Immediate path when debounce_sec <= 0
        self._evaluate_reload(primary=primary, manual=manual, dark_theme=dark_theme)
        return self.get_state()

    def _on_debounce_fire(self, seq: int, primary: str, manual: bool, dark_theme: bool | None) -> None:
        with self._lock:
            if self._closed or seq != self._debounce_seq:
                return
            self._timer = None
        self._evaluate_reload(primary=primary, manual=manual, dark_theme=dark_theme)

    def on_status_update(self, status_payload: dict[str, Any]) -> dict[str, Any]:
        visible = status_payload.get("visible") is True
        if not visible:
            return self.get_state()

        with self._lock:
            if self._closed or not self._pending_reload or not self._pending_color:
                return self._state_unlocked()
            if self._retry_timer is not None:
                self._retry_timer.cancel()
                self._retry_timer = None
            pending_color = self._pending_color
            pending_manual = self._pending_manual
            pending_dark = self._pending_dark_theme

        self._evaluate_reload(primary=pending_color, manual=pending_manual, dark_theme=pending_dark)
        return self.get_state()

    def shutdown(self) -> None:
        with self._lock:
            self._closed = True
            if self._timer is not None:
                self._timer.cancel()
                self._timer = None
            if self._retry_timer is not None:
                self._retry_timer.cancel()
                self._retry_timer = None

    def _state_unlocked(self) -> dict[str, Any]:
        return {
            "last_reloaded_color": self._last_reloaded_color,
            "last_reload_at": self._last_reload_at,
            "last_event_color": self._last_event_color,
            "pending_reload": self._pending_reload,
            "pending_color": self._pending_color,
            "last_reason": self._last_reason,
            "reload_count": self._reload_count,
            "last_focus_pkg": self._last_focus_pkg,
            "last_keyguard_showing": self._last_keyguard_showing,
        }

    def _evaluate_reload(self, *, primary: str, manual: bool, dark_theme: bool | None = None) -> None:
        with self._exec_lock:
            now = float(self._clock())
            with self._lock:
                if self._closed:
                    return
                if self._last_reloaded_color == primary and (
                    dark_theme is None
                    or self._last_dark_theme is None
                    or dark_theme == self._last_dark_theme
                ):
                    self._last_reason = "same_color"
                    if self._pending_color == primary:
                        self._pending_reload = False
                        self._pending_color = None
                        self._pending_dark_theme = None
                    self._log(f"reload skipped reason=same_color color={primary}")
                    return

                cooldown = self._manual_cooldown_sec if manual else self._auto_cooldown_sec
                if self._last_reload_at is not None and (now - self._last_reload_at) < cooldown:
                    remain = cooldown - (now - self._last_reload_at)
                    self._pending_reload = True
                    self._pending_color = primary
                    self._pending_dark_theme = dark_theme
                    self._pending_manual = manual
                    self._last_reason = "cooldown"
                    self._schedule_retry_locked(remain)
                    self._log(
                        f"reload queued reason=cooldown remain={remain:.1f}s color={primary} manual={manual}"
                    )
                    return

            # Strict fail-closed foreground game / keyguard protection
            try:
                focus_res = _coerce_ctl_result(
                    self._ctl_runner(list(CMD_APP_FOCUS), APP_FOCUS_TIMEOUT_SEC)
                )
            except Exception as exc:
                with self._lock:
                    self._pending_reload = True
                    self._pending_color = primary
                    self._pending_dark_theme = dark_theme
                    self._pending_manual = manual
                    self._last_reason = "deferred_foreground"
                    self._schedule_retry_locked(self._focus_retry_sec)
                self._log(f"reload deferred app-focus error={type(exc).__name__}")
                return

            keyguard, focus_pkg = (
                parse_app_focus(focus_res.stdout) if focus_res.returncode == 0 else (None, None)
            )
            is_safe_foreground = (keyguard is False) and (focus_pkg in ALLOWED_FOCUS_PKGS)

            if not is_safe_foreground:
                with self._lock:
                    self._last_keyguard_showing = keyguard
                    self._last_focus_pkg = focus_pkg
                    self._pending_reload = True
                    self._pending_color = primary
                    self._pending_dark_theme = dark_theme
                    self._pending_manual = manual
                    self._last_reason = "deferred_foreground"
                    self._schedule_retry_locked(self._focus_retry_sec)
                self._log(
                    f"reload deferred reason=deferred_foreground keyguard={keyguard} focus_pkg={focus_pkg}"
                )
                return

            # Optional host DayNight sync probe (silently ignored if host lacks ui-night whitelist)
            if isinstance(dark_theme, bool):
                try:
                    self._ctl_runner(
                        [CTL_BIN, "ui-night", "yes" if dark_theme else "no"],
                        5.0,
                    )
                except Exception:
                    pass

            # All checks passed: invoke fixed argument list (never interpolate external input)
            try:
                reload_res = _coerce_ctl_result(
                    self._ctl_runner(list(CMD_RELOAD_LAUNCHER), RELOAD_TIMEOUT_SEC)
                )
            except Exception as exc:
                with self._lock:
                    self._last_keyguard_showing = keyguard
                    self._last_focus_pkg = focus_pkg
                    self._pending_reload = True
                    self._pending_color = primary
                    self._pending_dark_theme = dark_theme
                    self._pending_manual = manual
                    self._last_reason = "reload_failed"
                self._log(f"reload failed error={type(exc).__name__}")
                return

            finished_at = float(self._clock())
            with self._lock:
                self._last_keyguard_showing = keyguard
                self._last_focus_pkg = focus_pkg
                if reload_res.returncode == 0:
                    self._last_reloaded_color = primary
                    self._last_dark_theme = dark_theme
                    self._last_reload_at = finished_at
                    self._pending_reload = False
                    self._pending_color = None
                    self._pending_dark_theme = None
                    self._pending_manual = False
                    self._last_reason = "reloaded"
                    self._reload_count += 1
                    self._log(f"reload succeeded color={primary} count={self._reload_count}")
                else:
                    self._pending_reload = True
                    self._pending_color = primary
                    self._pending_dark_theme = dark_theme
                    self._pending_manual = manual
                    self._last_reason = "reload_failed"
                    self._log(f"reload failed rc={reload_res.returncode} color={primary}")


class PackRepository:
    """Dynamic merged scanner for packs/, packs-private/, and packs/_profiles/."""

    def __init__(self, repo_root: Path) -> None:
        self.repo_root = repo_root.resolve()
        self.packs_dir = self.repo_root / "packs"
        self.packs_private_dir = self.repo_root / "packs-private"
        self._hash_cache: dict[str, tuple[int, int, str]] = {}
        self._cache_lock = threading.Lock()

    def _file_sha256(self, file_path: Path) -> tuple[str, int]:
        st = file_path.stat()
        key = str(file_path)
        with self._cache_lock:
            cached = self._hash_cache.get(key)
            if cached is not None and cached[0] == st.st_mtime_ns and cached[1] == st.st_size:
                return cached[2], st.st_size

        h = hashlib.sha256()
        with file_path.open("rb") as fp:
            while True:
                chunk = fp.read(65536)
                if not chunk:
                    break
                h.update(chunk)
        digest = h.hexdigest()
        with self._cache_lock:
            self._hash_cache[key] = (st.st_mtime_ns, st.st_size, digest)
        return digest, st.st_size

    def _collect_files(self, pack_dir: Path) -> dict[str, Path]:
        result: dict[str, Path] = {}
        if not pack_dir.is_dir():
            return result
        base = pack_dir.resolve()
        for dirpath, dirnames, filenames in os.walk(base):
            dirnames[:] = sorted(d for d in dirnames if not d.startswith("."))
            for fname in sorted(filenames):
                if fname.startswith("."):
                    continue
                fpath = (Path(dirpath) / fname).resolve()
                if not fpath.is_file() or not fpath.is_relative_to(base):
                    continue
                rel = fpath.relative_to(base).as_posix()
                result[rel] = fpath
        return result

    def build_index(self) -> dict[str, Any]:
        pack_ids: set[str] = set()
        for root in (self.packs_dir, self.packs_private_dir):
            if not root.is_dir():
                continue
            for child in root.iterdir():
                if not child.is_dir() or child.name.startswith("_") or child.name.startswith("."):
                    continue
                if (child / "pack.json").is_file():
                    pack_ids.add(child.name)

        packs_out: list[dict[str, Any]] = []
        for pid in sorted(pack_ids):
            pub_dir = self.packs_dir / pid
            priv_dir = self.packs_private_dir / pid
            priv_manifest = priv_dir / "pack.json"
            pub_manifest = pub_dir / "pack.json"

            if priv_manifest.is_file():
                source = "packs-private"
                manifest_path = priv_manifest
            elif pub_manifest.is_file():
                source = "packs"
                manifest_path = pub_manifest
            else:
                continue

            try:
                pack_data = json.loads(manifest_path.read_text(encoding="utf-8"))
            except Exception:
                continue
            if not isinstance(pack_data, dict):
                continue

            merged_files = self._collect_files(pub_dir)
            merged_files.update(self._collect_files(priv_dir))

            file_entries: list[dict[str, Any]] = []
            for rel_path in sorted(merged_files.keys()):
                digest, size = self._file_sha256(merged_files[rel_path])
                file_entries.append({"path": rel_path, "sha256": digest, "size": size})

            order_val = pack_data.get("order", 999)
            try:
                order_int = int(order_val)
            except (TypeError, ValueError):
                order_int = 999

            packs_out.append(
                {
                    "id": str(pack_data.get("id") or pid),
                    "name": str(pack_data.get("name") or pid),
                    "order": order_int,
                    "source": source,
                    "pack": pack_data,
                    "files": file_entries,
                }
            )

        packs_out.sort(key=lambda item: (item["order"], item["id"]))

        profiles_by_id: dict[str, dict[str, Any]] = {}
        for prof_root in (self.packs_dir / "_profiles", self.packs_private_dir / "_profiles"):
            if not prof_root.is_dir():
                continue
            for pfile in sorted(prof_root.glob("*.json")):
                if not pfile.is_file():
                    continue
                try:
                    pdata = json.loads(pfile.read_text(encoding="utf-8"))
                except Exception:
                    continue
                if not isinstance(pdata, dict):
                    continue
                prof_id = str(pdata.get("id") or pfile.stem)
                profiles_by_id[prof_id] = {
                    "id": prof_id,
                    "name": str(pdata.get("name") or prof_id),
                    "profile": pdata,
                }

        profiles_out = [profiles_by_id[k] for k in sorted(profiles_by_id.keys())]

        return {
            "schema": 1,
            "packs": packs_out,
            "profiles": profiles_out,
        }


def _safe_resolve_under(base_dir: Path, relpath: str) -> tuple[bool, Path | None]:
    """Resolve relpath under base_dir. Returns (is_safe, resolved_path)."""
    if "\x00" in relpath or "\\" in relpath:
        return False, None
    # Reject explicit parent traversal segments even before filesystem resolution
    parts = [p for p in relpath.split("/") if p]
    if any(p == ".." for p in parts):
        return False, None
    base_resolved = base_dir.resolve()
    rel_clean = relpath.lstrip("/")
    candidate = (base_resolved / rel_clean).resolve()
    if not candidate.is_relative_to(base_resolved):
        return False, None
    return True, candidate


def _guess_content_type(file_path: Path, default: str = "application/octet-stream") -> str:
    ext = file_path.suffix.lower()
    if ext == ".html":
        return "text/html; charset=utf-8"
    if ext == ".css":
        return "text/css; charset=utf-8"
    if ext in (".js", ".mjs"):
        return "application/javascript; charset=utf-8"
    if ext == ".json":
        return "application/json; charset=utf-8"
    if ext in (".glsl", ".frag", ".vert", ".txt"):
        return "text/plain; charset=utf-8"
    ctype, _ = mimetypes.guess_type(str(file_path))
    return ctype or default


class BridgeApp:
    """Shared state for the loopback HTTP bridge server."""

    def __init__(
        self,
        repo_root: Path,
        *,
        coordinator: IconReloadCoordinator | None = None,
        logger: BridgeLogger | None = None,
    ) -> None:
        self.repo_root = repo_root.resolve()
        self.preview_dir = self.repo_root / "preview"
        self.shaders_dir = self.repo_root / "shaders"
        self.packs_dir = self.repo_root / "packs"
        self.packs_private_dir = self.repo_root / "packs-private"
        self.dist_dir = self.repo_root / "dist"
        self.logger = logger or BridgeLogger(self.repo_root / "state" / "bridge.log")
        self.packs = PackRepository(self.repo_root)
        self.coordinator = coordinator or IconReloadCoordinator(logger=self.logger.info)

        self._status_lock = threading.Lock()
        self._engine_status: dict[str, Any] = {}

    def get_engine_status(self) -> dict[str, Any]:
        with self._status_lock:
            return dict(self._engine_status)

    def update_engine_status(self, payload: dict[str, Any]) -> dict[str, Any]:
        with self._status_lock:
            self._engine_status.update(payload)
            self._engine_status["updated_at"] = datetime.now(timezone.utc).strftime(
                "%Y-%m-%dT%H:%M:%SZ"
            )
            snapshot = dict(self._engine_status)
        self.coordinator.on_status_update(payload)
        return snapshot


class BridgeRequestHandler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    @property
    def app(self) -> BridgeApp:
        return self.server.app  # type: ignore[attr-defined]

    def log_message(self, format: str, *args: Any) -> None:
        # Suppress default stderr logging; structured sanitized logs are written explicitly.
        return

    def _log_request(self, method: str, path: str, status: int) -> None:
        self.app.logger.info(f"{method} {path} -> {status}")

    def _send_bytes(
        self,
        status: int,
        body: bytes,
        content_type: str,
        *,
        cache_control: str = "no-store",
        extra_headers: dict[str, str] | None = None,
        head_only: bool = False,
        log_path: str = "",
    ) -> None:
        self.send_response(status)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", cache_control)
        self.send_header("X-Content-Type-Options", "nosniff")
        if extra_headers:
            for k, v in extra_headers.items():
                self.send_header(k, v)
        self.end_headers()
        if not head_only and body:
            self.wfile.write(body)
        self._log_request(self.command, log_path or urlsplit(self.path).path, status)

    def _send_json(
        self,
        status: int,
        payload: dict[str, Any],
        *,
        cache_control: str = "no-store",
        head_only: bool = False,
        log_path: str = "",
    ) -> None:
        body = json.dumps(payload, ensure_ascii=False).encode("utf-8")
        self._send_bytes(
            status,
            body,
            "application/json; charset=utf-8",
            cache_control=cache_control,
            head_only=head_only,
            log_path=log_path,
        )

    def _send_file(
        self,
        file_path: Path,
        *,
        content_type: str | None = None,
        cache_control: str = "no-store",
        head_only: bool = False,
        log_path: str = "",
    ) -> None:
        if not file_path.is_file():
            self._send_json(
                HTTPStatus.NOT_FOUND,
                {"ok": False, "error": "not_found"},
                head_only=head_only,
                log_path=log_path,
            )
            return
        try:
            data = file_path.read_bytes()
        except OSError:
            self._send_json(
                HTTPStatus.INTERNAL_SERVER_ERROR,
                {"ok": False, "error": "read_error"},
                head_only=head_only,
                log_path=log_path,
            )
            return
        ctype = content_type or _guess_content_type(file_path)
        self._send_bytes(
            HTTPStatus.OK,
            data,
            ctype,
            cache_control=cache_control,
            head_only=head_only,
            log_path=log_path,
        )

    def _handle_get_or_head(self, *, head_only: bool) -> None:
        raw_path = urlsplit(self.path).path
        decoded_path = unquote(raw_path)

        if decoded_path == "/healthz":
            self._send_json(
                HTTPStatus.OK,
                {"ok": True, "service": SERVICE_NAME},
                head_only=head_only,
                log_path=raw_path,
            )
            return

        if decoded_path in ("/", "/preview"):
            self._send_bytes(
                HTTPStatus.FOUND,
                b"",
                "text/plain; charset=utf-8",
                extra_headers={"Location": "/preview/"},
                head_only=head_only,
                log_path=raw_path,
            )
            return

        if decoded_path == "/preview/":
            self._send_file(
                self.app.preview_dir / "index.html",
                content_type="text/html; charset=utf-8",
                cache_control="no-store",
                head_only=head_only,
                log_path=raw_path,
            )
            return

        if decoded_path.startswith("/preview/"):
            rel = decoded_path[len("/preview/") :]
            safe, resolved = _safe_resolve_under(self.app.preview_dir, rel)
            if not safe or resolved is None:
                self._send_json(
                    HTTPStatus.FORBIDDEN,
                    {"ok": False, "error": "forbidden_path"},
                    head_only=head_only,
                    log_path=raw_path,
                )
                return
            self._send_file(
                resolved,
                cache_control="no-store",
                head_only=head_only,
                log_path=raw_path,
            )
            return

        if decoded_path.startswith("/shaders/"):
            rel = decoded_path[len("/shaders/") :]
            safe, resolved = _safe_resolve_under(self.app.shaders_dir, rel)
            if not safe or resolved is None:
                self._send_json(
                    HTTPStatus.FORBIDDEN,
                    {"ok": False, "error": "forbidden_path"},
                    head_only=head_only,
                    log_path=raw_path,
                )
                return
            self._send_file(
                resolved,
                content_type="text/plain; charset=utf-8",
                cache_control="no-store",
                head_only=head_only,
                log_path=raw_path,
            )
            return

        if decoded_path == "/packs/index.json":
            index_payload = self.app.packs.build_index()
            self._send_json(
                HTTPStatus.OK,
                index_payload,
                cache_control="no-store",
                head_only=head_only,
                log_path=raw_path,
            )
            return

        if decoded_path.startswith("/packs/"):
            rest = decoded_path[len("/packs/") :]
            if "\x00" in rest or "\\" in rest or "/" not in rest:
                status = HTTPStatus.FORBIDDEN if ".." in rest or "\x00" in rest or "\\" in rest else HTTPStatus.NOT_FOUND
                self._send_json(
                    status,
                    {"ok": False, "error": "forbidden_path" if status == HTTPStatus.FORBIDDEN else "not_found"},
                    head_only=head_only,
                    log_path=raw_path,
                )
                return
            pack_id, rel = rest.split("/", 1)
            if pack_id in ("", ".", "..") or not rel:
                self._send_json(
                    HTTPStatus.FORBIDDEN,
                    {"ok": False, "error": "forbidden_path"},
                    head_only=head_only,
                    log_path=raw_path,
                )
                return

            priv_base = self.app.packs_private_dir / pack_id
            pub_base = self.app.packs_dir / pack_id
            priv_safe, priv_resolved = _safe_resolve_under(priv_base, rel)
            pub_safe, pub_resolved = _safe_resolve_under(pub_base, rel)
            if not priv_safe or not pub_safe:
                self._send_json(
                    HTTPStatus.FORBIDDEN,
                    {"ok": False, "error": "forbidden_path"},
                    head_only=head_only,
                    log_path=raw_path,
                )
                return

            is_art = rel.startswith("art/")
            cache_hdr = "private, max-age=60" if is_art else "no-store"

            if priv_resolved is not None and priv_resolved.is_file():
                self._send_file(
                    priv_resolved,
                    cache_control=cache_hdr,
                    head_only=head_only,
                    log_path=raw_path,
                )
                return
            if pub_resolved is not None and pub_resolved.is_file():
                self._send_file(
                    pub_resolved,
                    cache_control=cache_hdr,
                    head_only=head_only,
                    log_path=raw_path,
                )
                return

            self._send_json(
                HTTPStatus.NOT_FOUND,
                {"ok": False, "error": "not_found"},
                head_only=head_only,
                log_path=raw_path,
            )
            return

        if decoded_path == "/apk/latest.apk":
            apk_path = self.app.dist_dir / "latest.apk"
            self._send_file(
                apk_path,
                content_type="application/vnd.android.package-archive",
                cache_control="no-store",
                head_only=head_only,
                log_path=raw_path,
            )
            return

        if decoded_path == "/status":
            self._send_json(
                HTTPStatus.OK,
                {
                    "ok": True,
                    "service": SERVICE_NAME,
                    "engine_status": self.app.get_engine_status(),
                    "reload_state": self.app.coordinator.get_state(),
                },
                cache_control="no-store",
                head_only=head_only,
                log_path=raw_path,
            )
            return

        self._send_json(
            HTTPStatus.NOT_FOUND,
            {"ok": False, "error": "not_found"},
            head_only=head_only,
            log_path=raw_path,
        )

    def do_GET(self) -> None:
        self._handle_get_or_head(head_only=False)

    def do_HEAD(self) -> None:
        self._handle_get_or_head(head_only=True)

    def _read_json_body(self, log_path: str) -> dict[str, Any] | None:
        raw_cl = self.headers.get("Content-Length")
        if raw_cl is None:
            self._send_json(
                HTTPStatus.LENGTH_REQUIRED,
                {"ok": False, "error": "content_length_required"},
                log_path=log_path,
            )
            return None
        try:
            content_length = int(raw_cl)
        except ValueError:
            self._send_json(
                HTTPStatus.BAD_REQUEST,
                {"ok": False, "error": "invalid_content_length"},
                log_path=log_path,
            )
            return None
        if content_length < 0:
            self._send_json(
                HTTPStatus.BAD_REQUEST,
                {"ok": False, "error": "invalid_content_length"},
                log_path=log_path,
            )
            return None
        if content_length > MAX_POST_BYTES:
            self.close_connection = True
            self._send_json(
                HTTPStatus.REQUEST_ENTITY_TOO_LARGE,
                {"ok": False, "error": "payload_too_large", "max_bytes": MAX_POST_BYTES},
                log_path=log_path,
            )
            return None

        raw_body = self.rfile.read(content_length)
        if len(raw_body) > MAX_POST_BYTES:
            self.close_connection = True
            self._send_json(
                HTTPStatus.REQUEST_ENTITY_TOO_LARGE,
                {"ok": False, "error": "payload_too_large", "max_bytes": MAX_POST_BYTES},
                log_path=log_path,
            )
            return None

        try:
            parsed = json.loads(raw_body.decode("utf-8"))
        except Exception:
            self._send_json(
                HTTPStatus.BAD_REQUEST,
                {"ok": False, "error": "invalid_json"},
                log_path=log_path,
            )
            return None

        if not isinstance(parsed, dict):
            self._send_json(
                HTTPStatus.BAD_REQUEST,
                {"ok": False, "error": "json_object_required"},
                log_path=log_path,
            )
            return None
        return parsed

    def do_POST(self) -> None:
        raw_path = urlsplit(self.path).path
        decoded_path = unquote(raw_path)

        if decoded_path not in ("/status", "/events"):
            self._send_json(
                HTTPStatus.NOT_FOUND,
                {"ok": False, "error": "not_found"},
                log_path=raw_path,
            )
            return

        payload = self._read_json_body(raw_path)
        if payload is None:
            return

        if decoded_path == "/status":
            engine_status = self.app.update_engine_status(payload)
            self._send_json(
                HTTPStatus.OK,
                {
                    "ok": True,
                    "service": SERVICE_NAME,
                    "engine_status": engine_status,
                    "reload_state": self.app.coordinator.get_state(),
                },
                log_path=raw_path,
            )
            return

        if decoded_path == "/events":
            event_type = payload.get("type")
            if event_type == "transition_done":
                reload_state = self.app.coordinator.on_transition_done(payload)
                self._send_json(
                    HTTPStatus.OK,
                    {
                        "ok": True,
                        "accepted": True,
                        "reload_state": reload_state,
                    },
                    log_path=raw_path,
                )
                return

            self._send_json(
                HTTPStatus.BAD_REQUEST,
                {"ok": False, "error": "unsupported_event_type"},
                log_path=raw_path,
            )


class BridgeServer(ThreadingHTTPServer):
    allow_reuse_address = True
    daemon_threads = True

    def __init__(
        self,
        server_address: tuple[str, int],
        app: BridgeApp,
    ) -> None:
        host, port = server_address
        validate_bind_host(host)
        self.app = app
        super().__init__((host, port), BridgeRequestHandler)

    def server_close(self) -> None:
        try:
            self.app.coordinator.shutdown()
        finally:
            super().server_close()


def create_server(
    repo_root: str | Path,
    *,
    host: str = DEFAULT_HOST,
    port: int = DEFAULT_PORT,
    coordinator: IconReloadCoordinator | None = None,
    log_file: Path | None = None,
) -> BridgeServer:
    validate_bind_host(host)
    root_path = Path(repo_root).resolve()
    logger = BridgeLogger(log_file)
    app = BridgeApp(root_path, coordinator=coordinator, logger=logger)
    return BridgeServer((host, port), app)


def parse_args(argv: list[str] | None = None) -> argparse.Namespace:
    default_root = Path(__file__).resolve().parent.parent
    parser = argparse.ArgumentParser(description="Y700 Live Theme loopback HTTP bridge")
    parser.add_argument("--host", default=DEFAULT_HOST, help="Loopback bind host (default: 127.0.0.1)")
    parser.add_argument("--port", type=int, default=DEFAULT_PORT, help="Bind port (default: 47700)")
    parser.add_argument("--root", type=Path, default=default_root, help="Repository root directory")
    parser.add_argument(
        "--log-file",
        type=Path,
        default=None,
        help="Log file path (default: <root>/state/bridge.log)",
    )
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    args = parse_args(argv)
    validate_bind_host(args.host)
    root = args.root.resolve()
    log_file = args.log_file if args.log_file is not None else (root / "state" / "bridge.log")
    server = create_server(root, host=args.host, port=args.port, log_file=log_file)
    server.app.logger.info(f"bridge listening on {args.host}:{args.port}")

    stop_event = threading.Event()

    def _handle_signal(_signum: int, _frame: Any) -> None:
        if not stop_event.is_set():
            stop_event.set()
            threading.Thread(target=server.shutdown, daemon=True).start()

    signal.signal(signal.SIGTERM, _handle_signal)
    signal.signal(signal.SIGINT, _handle_signal)

    try:
        server.serve_forever(poll_interval=0.25)
    finally:
        server.app.logger.info("bridge shutting down")
        server.server_close()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
