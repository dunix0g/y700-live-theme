#!/usr/bin/env python3
"""Unit tests for loopback bridge, IconReloadCoordinator, pack validator, and safety gate."""

from __future__ import annotations

import http.client
import json
import os
import sys
import tempfile
import threading
import time
import unittest
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent.parent
TOOLS_DIR = REPO_ROOT / "tools"
if str(TOOLS_DIR) not in sys.path:
    sys.path.insert(0, str(TOOLS_DIR))

import bridge  # noqa: E402
import check_public_safety  # noqa: E402
import validate_packs  # noqa: E402


class FakeClock:
    def __init__(self, now: float = 1000.0) -> None:
        self.now = float(now)

    def __call__(self) -> float:
        return self.now

    def advance(self, delta: float) -> None:
        self.now += float(delta)


class MockCtlRunner:
    """In-memory mock for `/usr/local/bin/y700-ctl` (never touches host state)."""

    def __init__(
        self,
        *,
        focus_stdout: str = "wakefulness=Awake\nkeyguard_showing=false\nfocus_pkg=com.zui.launcher\n",
        focus_rc: int = 0,
        reload_rc: int = 0,
    ) -> None:
        self.focus_stdout = focus_stdout
        self.focus_rc = focus_rc
        self.reload_rc = reload_rc
        self.calls: list[tuple[list[str], float]] = []
        self._lock = threading.Lock()
        self.reload_event = threading.Event()

    def __call__(self, argv: list[str], timeout: float) -> bridge.CtlResult:
        with self._lock:
            self.calls.append((list(argv), float(timeout)))
        if len(argv) >= 2 and argv[1] == "app-focus":
            return bridge.CtlResult(self.focus_rc, self.focus_stdout, "")
        if len(argv) >= 2 and argv[1] == "ztool-reload-ui":
            self.reload_event.set()
            return bridge.CtlResult(self.reload_rc, "ok\n", "")
        return bridge.CtlResult(1, "", "unexpected command")

    def reload_calls(self) -> list[tuple[list[str], float]]:
        with self._lock:
            return [c for c in self.calls if len(c[0]) >= 2 and c[0][1] == "ztool-reload-ui"]


class BridgeSecurityAndRoutesTest(unittest.TestCase):
    def setUp(self) -> None:
        self.tmpdir = tempfile.TemporaryDirectory()
        self.tmp_root = Path(self.tmpdir.name)
        (self.tmp_root / "preview").mkdir(parents=True)
        (self.tmp_root / "preview" / "index.html").write_text("<html>preview</html>", encoding="utf-8")
        (self.tmp_root / "shaders" / "lib").mkdir(parents=True)
        (self.tmp_root / "shaders" / "lib" / "sample.glsl").write_text("float f() { return 1.0; }\n", encoding="utf-8")
        (self.tmp_root / "packs" / "demo").mkdir(parents=True)
        (self.tmp_root / "packs" / "demo" / "pack.json").write_text(
            json.dumps({"schema": 1, "id": "demo", "name": "Demo", "order": 1, "variants": {}}),
            encoding="utf-8",
        )
        (self.tmp_root / "packs-private" / "demo" / "art").mkdir(parents=True)
        (self.tmp_root / "packs-private" / "demo" / "art" / "a.jpg").write_bytes(b"\xff\xd8\xffdemo")
        (self.tmp_root / "dist").mkdir(parents=True)
        (self.tmp_root / "secret.txt").write_text("outside-root-secret", encoding="utf-8")

        self.clock = FakeClock()
        self.ctl = MockCtlRunner()
        self.coordinator = bridge.IconReloadCoordinator(
            clock=self.clock,
            ctl_runner=self.ctl,
            debounce_sec=0.0,
        )
        self.server = bridge.create_server(
            self.tmp_root,
            host="127.0.0.1",
            port=0,
            coordinator=self.coordinator,
            log_file=self.tmp_root / "state" / "bridge.log",
        )
        self.port = self.server.server_address[1]
        self.thread = threading.Thread(target=self.server.serve_forever, kwargs={"poll_interval": 0.05}, daemon=True)
        self.thread.start()

    def tearDown(self) -> None:
        self.server.shutdown()
        self.server.server_close()
        self.thread.join(timeout=2)
        self.tmpdir.cleanup()

    def _request(
        self,
        method: str,
        path: str,
        body: bytes | None = None,
        headers: dict[str, str] | None = None,
    ) -> tuple[int, dict[str, str], bytes]:
        conn = http.client.HTTPConnection("127.0.0.1", self.port, timeout=5)
        try:
            hdrs = dict(headers or {})
            if body is not None and "Content-Length" not in hdrs:
                hdrs["Content-Length"] = str(len(body))
            conn.request(method, path, body=body, headers=hdrs)
            resp = conn.getresponse()
            data = resp.read()
            resp_headers = {k.lower(): v for k, v in resp.getheaders()}
            return resp.status, resp_headers, data
        finally:
            conn.close()

    def test_reject_non_loopback_bind_hosts(self) -> None:
        for bad_host in ("0.0.0.0", "::", "192." + "168.1.10", "10." + "0.0.5", "example.invalid"):
            with self.subTest(host=bad_host):
                with self.assertRaises(ValueError):
                    bridge.validate_bind_host(bad_host)
                with self.assertRaises(ValueError):
                    bridge.create_server(self.tmp_root, host=bad_host, port=0)

        for ok_host in ("127.0.0.1", "::1", "localhost"):
            self.assertEqual(bridge.validate_bind_host(ok_host), ok_host)

    def test_healthz_redirects_preview_shaders_and_apk(self) -> None:
        status, headers, body = self._request("GET", "/healthz")
        self.assertEqual(status, 200)
        self.assertEqual(headers.get("cache-control"), "no-store")
        self.assertEqual(json.loads(body), {"ok": True, "service": "y700-live-bridge"})

        for redir in ("/", "/preview"):
            status, headers, _ = self._request("GET", redir)
            self.assertEqual(status, 302)
            self.assertEqual(headers.get("location"), "/preview/")

        status, headers, body = self._request("GET", "/preview/?selftest=1&hideui=1")
        self.assertEqual(status, 200)
        self.assertEqual(headers.get("cache-control"), "no-store")
        self.assertEqual(body, b"<html>preview</html>")

        status, headers, body = self._request("GET", "/shaders/lib/sample.glsl?v=2")
        self.assertEqual(status, 200)
        self.assertEqual(headers.get("content-type"), "text/plain; charset=utf-8")
        self.assertEqual(headers.get("cache-control"), "no-store")
        self.assertIn(b"return 1.0", body)

        status, _, _ = self._request("GET", "/apk/latest.apk")
        self.assertEqual(status, 404)

        (self.tmp_root / "dist" / "latest.apk").write_bytes(b"PK\x03\x04fakeapk")
        status, headers, body = self._request("GET", "/apk/latest.apk")
        self.assertEqual(status, 200)
        self.assertEqual(headers.get("content-type"), "application/vnd.android.package-archive")
        self.assertEqual(body, b"PK\x03\x04fakeapk")

        status, headers, body = self._request("GET", "/packs/demo/art/a.jpg")
        self.assertEqual(status, 200)
        self.assertEqual(body, b"\xff\xd8\xffdemo")
        self.assertIn("max-age=", headers.get("cache-control", ""))

    def test_path_traversal_returns_403(self) -> None:
        # Symlink escaping pack directory
        escape_link = self.tmp_root / "packs" / "demo" / "escape.txt"
        os.symlink(self.tmp_root / "secret.txt", escape_link)

        traversal_paths = [
            "/packs/demo/../../secret.txt",
            "/packs/demo/%2e%2e/%2e%2e/secret.txt",
            "/packs/../../secret.txt",
            "/packs/demo/escape.txt",
            "/shaders/../secret.txt",
            "/shaders/%2e%2e/secret.txt",
            "/preview/../secret.txt",
        ]
        for path in traversal_paths:
            with self.subTest(path=path):
                status, _, _ = self._request("GET", path)
                self.assertEqual(status, 403)

    def test_post_body_over_4096_returns_413(self) -> None:
        oversized = json.dumps({"type": "transition_done", "pad": "x" * 4200}).encode("utf-8")
        self.assertGreater(len(oversized), 4096)

        for endpoint in ("/events", "/status"):
            with self.subTest(endpoint=endpoint):
                status, _, body = self._request(
                    "POST",
                    endpoint,
                    body=oversized,
                    headers={"Content-Type": "application/json"},
                )
                self.assertEqual(status, 413)
                self.assertEqual(json.loads(body).get("error"), "payload_too_large")

        ok_payload = json.dumps({"visible": True, "pack": "gallery"}).encode("utf-8")
        status, _, body = self._request(
            "POST",
            "/status",
            body=ok_payload,
            headers={"Content-Type": "application/json"},
        )
        self.assertEqual(status, 200)
        parsed = json.loads(body)
        self.assertTrue(parsed["ok"])
        self.assertEqual(parsed["engine_status"]["pack"], "gallery")


class RealRepoPacksIndexTest(unittest.TestCase):
    def test_packs_index_merges_private_gallery_9_artworks_and_profiles(self) -> None:
        with tempfile.TemporaryDirectory() as tmpdir:
            server = bridge.create_server(
                REPO_ROOT,
                host="127.0.0.1",
                port=0,
                coordinator=bridge.IconReloadCoordinator(ctl_runner=MockCtlRunner()),
                log_file=Path(tmpdir) / "bridge.log",
            )
            port = server.server_address[1]
            thread = threading.Thread(target=server.serve_forever, kwargs={"poll_interval": 0.05}, daemon=True)
            thread.start()
            try:
                conn = http.client.HTTPConnection("127.0.0.1", port, timeout=10)
                conn.request("GET", "/packs/index.json")
                resp = conn.getresponse()
                self.assertEqual(resp.status, 200)
                data = json.loads(resp.read().decode("utf-8"))
                conn.close()

                self.assertEqual(data["schema"], 1)
                pack_ids = [p["id"] for p in data["packs"]]
                self.assertEqual(pack_ids, ["gallery", "telemetry", "riso", "tactical", "pixel"])
                self.assertNotIn("_profiles", pack_ids)
                self.assertNotIn("_template", pack_ids)

                gallery = data["packs"][0]
                self.assertEqual(gallery["id"], "gallery")
                file_paths = {f["path"]: f for f in gallery["files"]}
                self.assertIn("pack.json", file_paths)

                has_private_gallery = (REPO_ROOT / "packs-private" / "gallery" / "pack.json").is_file()
                if has_private_gallery:
                    self.assertEqual(gallery["source"], "packs-private")
                    artworks = []
                    for variant in gallery["pack"]["variants"].values():
                        artworks.extend(variant.get("artworks", []))
                    self.assertEqual(len(artworks), 9)

                    for art in artworks:
                        rel = art["file"]
                        self.assertIn(rel, file_paths)
                        self.assertEqual(len(file_paths[rel]["sha256"]), 64)
                        self.assertGreater(file_paths[rel]["size"], 0)
                else:
                    self.assertEqual(gallery["source"], "packs")

                profile_ids = [p["id"] for p in data["profiles"]]
                self.assertEqual(profile_ids, ["default", "gallery_daynight", "pixel_cycle"])

                if has_private_gallery:
                    # Fetch one private gallery artwork over loopback
                    conn = http.client.HTTPConnection("127.0.0.1", port, timeout=10)
                    conn.request("GET", "/packs/gallery/art/00_original_twilight_street.jpg")
                    resp = conn.getresponse()
                    art_bytes = resp.read()
                    conn.close()
                    self.assertEqual(resp.status, 200)
                    self.assertEqual(len(art_bytes), file_paths["art/00_original_twilight_street.jpg"]["size"])
            finally:
                server.shutdown()
                server.server_close()
                thread.join(timeout=2)


class IconReloadCoordinatorTest(unittest.TestCase):
    def test_debounce_coalesces_rapid_events(self) -> None:
        clock = FakeClock(1000.0)
        ctl = MockCtlRunner()
        coord = bridge.IconReloadCoordinator(
            clock=clock,
            ctl_runner=ctl,
            debounce_sec=0.06,
        )
        try:
            coord.on_transition_done({"type": "transition_done", "primary": "#111111", "manual": True})
            time.sleep(0.015)
            coord.on_transition_done({"type": "transition_done", "primary": "#222222", "manual": True})
            time.sleep(0.015)
            coord.on_transition_done({"type": "transition_done", "primary": "#33aa55", "manual": True})

            self.assertTrue(ctl.reload_event.wait(timeout=1.5))
            # Give state update a moment after ctl_runner returns
            deadline = time.monotonic() + 1.0
            while coord.get_state()["reload_count"] < 1 and time.monotonic() < deadline:
                time.sleep(0.01)

            state = coord.get_state()
            self.assertEqual(state["reload_count"], 1)
            self.assertEqual(state["last_reloaded_color"], "#33AA55")
            self.assertEqual(state["last_reason"], "reloaded")
            reloads = ctl.reload_calls()
            self.assertEqual(len(reloads), 1)
            self.assertEqual(reloads[0][0], ["/usr/local/bin/y700-ctl", "ztool-reload-ui", "launcher-icons"])
            self.assertEqual(reloads[0][1], 30.0)
        finally:
            coord.shutdown()

    def test_same_color_skipped(self) -> None:
        clock = FakeClock(2000.0)
        ctl = MockCtlRunner()
        coord = bridge.IconReloadCoordinator(clock=clock, ctl_runner=ctl, debounce_sec=0.0)
        try:
            coord.on_transition_done({"type": "transition_done", "primary": "#2F82C8", "manual": True})
            self.assertEqual(coord.get_state()["reload_count"], 1)

            clock.advance(500.0)
            coord.on_transition_done({"type": "transition_done", "primary": "#2f82c8", "manual": True})
            state = coord.get_state()
            self.assertEqual(state["reload_count"], 1)
            self.assertEqual(state["last_reason"], "same_color")
            self.assertEqual(len(ctl.reload_calls()), 1)
        finally:
            coord.shutdown()

    def test_manual_and_auto_cooldown_rate_limits(self) -> None:
        clock = FakeClock(3000.0)
        ctl = MockCtlRunner()
        coord = bridge.IconReloadCoordinator(clock=clock, ctl_runner=ctl, debounce_sec=0.0)
        try:
            coord.on_transition_done({"type": "transition_done", "primary": "#102030", "manual": True})
            self.assertEqual(coord.get_state()["reload_count"], 1)

            # Manual within 10s -> queued for retry
            clock.advance(9.0)
            coord.on_transition_done({"type": "transition_done", "primary": "#405060", "manual": True})
            state = coord.get_state()
            self.assertEqual(state["reload_count"], 1)
            self.assertEqual(state["last_reason"], "cooldown")
            self.assertEqual(state["pending_color"], "#405060")

            # Manual after 10s -> allowed
            clock.advance(2.0)
            coord.on_transition_done({"type": "transition_done", "primary": "#405060", "manual": True})
            self.assertEqual(coord.get_state()["reload_count"], 2)
            self.assertEqual(coord.get_state()["last_reloaded_color"], "#405060")

            # Auto within 300s -> queued even after 200s
            clock.advance(200.0)
            coord.on_transition_done({"type": "transition_done", "primary": "#708090", "manual": False})
            state = coord.get_state()
            self.assertEqual(state["reload_count"], 2)
            self.assertEqual(state["last_reason"], "cooldown")
            self.assertEqual(state["pending_color"], "#708090")

            # Auto after 300s -> allowed
            clock.advance(101.0)
            coord.on_transition_done({"type": "transition_done", "primary": "#708090", "manual": False})
            self.assertEqual(coord.get_state()["reload_count"], 3)
            self.assertEqual(coord.get_state()["last_reloaded_color"], "#708090")
        finally:
            coord.shutdown()

    def test_retry_timer_monet_seed_and_ui_night_fallback(self) -> None:
        ctl = MockCtlRunner()
        coord = bridge.IconReloadCoordinator(
            clock=time.monotonic,
            ctl_runner=ctl,
            debounce_sec=0.0,
            manual_cooldown_sec=0.08,
            focus_retry_sec=0.08,
        )
        try:
            coord.on_transition_done(
                {
                    "type": "transition_done",
                    "primary": "#2A2C31",
                    "monet": {"seed": "#E8A23A", "style": "CMF"},
                    "dark_theme": True,
                    "manual": True,
                }
            )
            self.assertEqual(coord.get_state()["reload_count"], 1)
            self.assertEqual(coord.get_state()["last_reloaded_color"], "#E8A23A")
            # ui-night probe was attempted and its non-zero rc did not block launcher reload
            ui_night_calls = [c for c in ctl.calls if len(c[0]) >= 2 and c[0][1] == "ui-night"]
            self.assertEqual(len(ui_night_calls), 1)
            self.assertEqual(ui_night_calls[0][0], ["/usr/local/bin/y700-ctl", "ui-night", "yes"])

            # Rapid second switch inside 0.08s manual cooldown -> auto-retried by _retry_timer
            ctl.reload_event.clear()
            coord.on_transition_done(
                {
                    "type": "transition_done",
                    "primary": "#B04A60",
                    "dark_theme": True,
                    "manual": True,
                }
            )
            self.assertEqual(coord.get_state()["last_reason"], "cooldown")
            self.assertTrue(ctl.reload_event.wait(timeout=1.5))
            deadline = time.monotonic() + 1.0
            while coord.get_state()["reload_count"] < 2 and time.monotonic() < deadline:
                time.sleep(0.01)
            self.assertEqual(coord.get_state()["reload_count"], 2)
            self.assertEqual(coord.get_state()["last_reloaded_color"], "#B04A60")
            self.assertFalse(coord.get_state()["pending_reload"])
        finally:
            coord.shutdown()

    def test_foreground_game_and_keyguard_defer_then_resume_on_status(self) -> None:
        clock = FakeClock(4000.0)
        ctl = MockCtlRunner(
            focus_stdout="wakefulness=Awake\nkeyguard_showing=false\nfocus_pkg=com.example.game\n"
        )
        coord = bridge.IconReloadCoordinator(clock=clock, ctl_runner=ctl, debounce_sec=0.0)
        try:
            # Foreground game active -> deferred
            coord.on_transition_done(
                {
                    "type": "transition_done",
                    "pack": "gallery; rm -rf /",
                    "variant": "twilight",
                    "primary": "#8A56AC",
                    "manual": True,
                }
            )
            state = coord.get_state()
            self.assertEqual(state["reload_count"], 0)
            self.assertTrue(state["pending_reload"])
            self.assertEqual(state["pending_color"], "#8A56AC")
            self.assertEqual(state["last_reason"], "deferred_foreground")
            self.assertEqual(len(ctl.reload_calls()), 0)

            # Keyguard showing even on launcher -> still deferred
            ctl.focus_stdout = "wakefulness=Awake\nkeyguard_showing=true\nfocus_pkg=com.zui.launcher\n"
            coord.on_status_update({"visible": True})
            self.assertEqual(coord.get_state()["reload_count"], 0)
            self.assertEqual(coord.get_state()["last_reason"], "deferred_foreground")

            # Wallpaper not visible -> no reload attempt
            ctl.focus_stdout = "wakefulness=Awake\nkeyguard_showing=false\nfocus_pkg=com.zui.launcher\n"
            coord.on_status_update({"visible": False})
            self.assertEqual(coord.get_state()["reload_count"], 0)

            # Wallpaper visible + unlocked launcher -> deferred reload fires with fixed args
            coord.on_status_update({"visible": True})
            state = coord.get_state()
            self.assertEqual(state["reload_count"], 1)
            self.assertFalse(state["pending_reload"])
            self.assertIsNone(state["pending_color"])
            self.assertEqual(state["last_reloaded_color"], "#8A56AC")
            self.assertEqual(state["last_reason"], "reloaded")
            reloads = ctl.reload_calls()
            self.assertEqual(len(reloads), 1)
            self.assertEqual(reloads[0][0], ["/usr/local/bin/y700-ctl", "ztool-reload-ui", "launcher-icons"])
        finally:
            coord.shutdown()


class ValidatorsTest(unittest.TestCase):
    def test_validate_packs_no_shaders_positive_and_negative(self) -> None:
        # Positive: real repo packs + packs-private
        errors = validate_packs.validate_roots(
            [REPO_ROOT / "packs", REPO_ROOT / "packs-private"],
            shaders_root=None,
        )
        self.assertEqual(errors, [])

        # Negative: broken pack and profile in temp dir
        with tempfile.TemporaryDirectory() as tmpdir:
            root = Path(tmpdir)
            bad_pack_dir = root / "bad_pixel"
            bad_pack_dir.mkdir(parents=True)
            bad_pack = {
                "schema": 1,
                "id": "bad_pixel",
                "name": "Bad Pixel",
                "variants": {
                    "day": {
                        "scene": "pixel_rooftop",
                        "sampling": "linear",
                        "logical_size": [0, 238],
                        "palette": ["#112233"],
                        "focus": [1.5, -0.1],
                        "colors": {
                            "primary": "not-a-hex",
                            "secondary": "#112233",
                            "tertiary": "#445566",
                            "dark_theme": "yes",
                            "dark_text": False,
                        },
                        "monet": {
                            "seed": "bad-seed",
                            "style": "NO_SUCH_STYLE",
                            "accent_saturation": 999,
                            "pitch_black": "no",
                        },
                        "artworks": [
                            {
                                "file": "../escape.jpg",
                                "focus": [0.5, 0.5],
                                "colors": {
                                    "primary": "#112233",
                                    "secondary": "#223344",
                                    "tertiary": "#334455",
                                    "dark_theme": False,
                                    "dark_text": False,
                                },
                            }
                        ],
                    }
                },
            }
            (bad_pack_dir / "pack.json").write_text(json.dumps(bad_pack), encoding="utf-8")

            prof_dir = root / "_profiles"
            prof_dir.mkdir()
            bad_profile = {
                "schema": 1,
                "id": "bad_prof",
                "rules": [
                    {
                        "at": "25:99",
                        "target": {"pack": "missing_pack", "variant": "day"},
                        "transition": {"shader": "unknown_shader", "duration_ms": 50},
                    }
                ],
            }
            (prof_dir / "bad.json").write_text(json.dumps(bad_profile), encoding="utf-8")

            errs = validate_packs.validate_roots([root], shaders_root=None)
            joined = "\n".join(errs)
            self.assertIn("sampling='nearest'", joined)
            self.assertIn("16-color palette", joined)
            self.assertIn("focus must be", joined)
            self.assertIn("invalid hex color", joined)
            self.assertIn("monet.style", joined)
            self.assertIn("monet.accent_saturation", joined)
            self.assertIn("escapes pack dir", joined)
            self.assertIn("invalid time", joined)
            self.assertIn("unknown transition shader", joined)

    def test_check_public_safety_positive_and_negative(self) -> None:
        # Positive: clean temp repo
        with tempfile.TemporaryDirectory() as tmpdir:
            clean = Path(tmpdir)
            (clean / "README.md").write_text("Clean documentation using 127.0.0.1 only.\n", encoding="utf-8")
            (clean / "tiny.png").write_bytes(b"\x89PNG" + b"\x00" * 100)
            self.assertEqual(check_public_safety.scan_repo(clean), [])

        # Negative: sensitive strings, keystore, oversized raster image
        with tempfile.TemporaryDirectory() as tmpdir:
            dirty = Path(tmpdir)
            fake_email = "alice" + "@" + "example" + ".com"
            fake_ip = "192." + "168." + "10.42"
            fake_tok = "ghp_" + "A" * 24
            (dirty / "leak.txt").write_text(
                f"contact={fake_email}\nhost={fake_ip}\ntoken={fake_tok}\n",
                encoding="utf-8",
            )
            (dirty / "release.keystore").write_bytes(b"secret")
            (dirty / "big.jpg").write_bytes(b"\xff\xd8" + b"\x00" * (check_public_safety.MAX_IMAGE_BYTES + 10))

            violations = check_public_safety.scan_repo(dirty)
            joined = "\n".join(violations)
            self.assertIn("email address detected", joined)
            self.assertIn("private/Tailscale IP detected", joined)
            self.assertIn("secret/token pattern detected", joined)
            self.assertIn("forbidden key/credential file", joined)
            self.assertIn("large raster image", joined)


if __name__ == "__main__":
    unittest.main()
