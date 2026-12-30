#!/usr/bin/env python3
"""Schema and asset validator for Y700 Live Theme packs and rule profiles."""

from __future__ import annotations

import json
import re
import sys
from pathlib import Path

HEX_RE = re.compile(r"^#[0-9A-Fa-f]{6}$")
TIME_RE = re.compile(r"^([01]\d|2[0-3]):([0-5]\d)$")
BUILTIN_SCENES = {"gallery", "telemetry", "riso", "tactical", "pixel_rooftop"}
BUILTIN_TRANSITIONS = {
    "osc_line",
    "riso_register",
    "radar_sweep",
    "pixel_collapse",
    "pixel_collapse:reverse",
    "shadow_hour",
    "light_ripple",
    "crossfade",
}
VALID_MONET_STYLES = {
    "TONAL_SPOT",
    "VIBRANT",
    "EXPRESSIVE",
    "RAINBOW",
    "FRUIT_SALAD",
    "SPRITZ",
    "MONOCHROMATIC",
    "FIDELITY",
    "CONTENT",
    "CMF",
}


def _check_hex(val: object, ctx: str, errors: list[str]) -> None:
    if not isinstance(val, str) or not HEX_RE.match(val):
        errors.append(f"{ctx}: invalid hex color {val!r}")


def _check_focus(val: object, ctx: str, errors: list[str]) -> None:
    if (
        not isinstance(val, list)
        or len(val) != 2
        or not all(isinstance(v, (int, float)) and 0.0 <= float(v) <= 1.0 for v in val)
    ):
        errors.append(f"{ctx}: focus must be [0..1, 0..1], got {val!r}")


def _check_colors(obj: object, ctx: str, errors: list[str]) -> None:
    if not isinstance(obj, dict):
        errors.append(f"{ctx}: colors must be an object")
        return
    for key in ("primary", "secondary", "tertiary"):
        _check_hex(obj.get(key), f"{ctx}.colors.{key}", errors)
    for key in ("dark_theme", "dark_text"):
        if not isinstance(obj.get(key), bool):
            errors.append(f"{ctx}.colors.{key}: must be boolean")


def _check_monet(obj: object, ctx: str, errors: list[str]) -> None:
    if not isinstance(obj, dict):
        errors.append(f"{ctx}.monet: must be an object")
        return
    _check_hex(obj.get("seed"), f"{ctx}.monet.seed", errors)
    style = obj.get("style", "TONAL_SPOT")
    if not isinstance(style, str) or style.upper() not in VALID_MONET_STYLES:
        errors.append(f"{ctx}.monet.style: unsupported style {style!r}")
    for key in ("accent_saturation", "background_saturation", "background_lightness"):
        if key in obj:
            val = obj[key]
            if isinstance(val, bool) or not isinstance(val, int) or not (0 <= val <= 200):
                errors.append(f"{ctx}.monet.{key}: must be integer in 0..200, got {val!r}")
    for key in ("pitch_black", "accurate_shades"):
        if key in obj and not isinstance(obj[key], bool):
            errors.append(f"{ctx}.monet.{key}: must be boolean")


def validate_pack_file(pack_path: Path, shaders_root: Path | None = None) -> list[str]:
    errors: list[str] = []
    pack_dir = pack_path.parent
    try:
        data = json.loads(pack_path.read_text(encoding="utf-8"))
    except Exception as exc:
        return [f"{pack_path}: invalid JSON ({exc})"]

    if data.get("schema") != 1:
        errors.append(f"{pack_path}: unsupported schema {data.get('schema')!r}")
    if not isinstance(data.get("id"), str) or not data["id"]:
        errors.append(f"{pack_path}: missing pack id")
    if not isinstance(data.get("name"), str) or not data["name"]:
        errors.append(f"{pack_path}: missing pack name")

    variants = data.get("variants")
    if not isinstance(variants, dict) or not variants:
        errors.append(f"{pack_path}: variants must be a non-empty object")
        return errors

    for vname, var in variants.items():
        ctx = f"{pack_path}:{vname}"
        if not isinstance(var, dict):
            errors.append(f"{ctx}: variant must be an object")
            continue

        scene = var.get("scene")
        if not isinstance(scene, str) or not scene:
            errors.append(f"{ctx}: missing scene")
        elif scene.startswith("pack:"):
            rel = scene.split("/", 1)[-1]
            if not (pack_dir / "shaders" / f"{rel}.frag").is_file():
                errors.append(f"{ctx}: custom scene shader missing ({rel}.frag)")
        elif scene not in BUILTIN_SCENES:
            errors.append(f"{ctx}: unknown built-in scene {scene!r}")
        elif shaders_root is not None and not (shaders_root / "scenes" / f"{scene}.frag").is_file():
            errors.append(f"{ctx}: built-in scene shader file missing: scenes/{scene}.frag")

        sampling = var.get("sampling", "linear")
        if sampling not in ("linear", "nearest"):
            errors.append(f"{ctx}: invalid sampling {sampling!r}")

        if scene == "pixel_rooftop":
            if sampling != "nearest":
                errors.append(f"{ctx}: pixel_rooftop must enforce sampling='nearest'")
            lsize = var.get("logical_size")
            if not (isinstance(lsize, list) and len(lsize) == 2 and all(isinstance(n, int) and n > 0 for n in lsize)):
                errors.append(f"{ctx}: pixel_rooftop requires positive integer logical_size [w, h]")
            pal = var.get("palette")
            if not isinstance(pal, list) or len(pal) != 16:
                errors.append(f"{ctx}: pixel_rooftop requires 16-color palette")
            else:
                for idx, col in enumerate(pal):
                    _check_hex(col, f"{ctx}.palette[{idx}]", errors)

        params = var.get("params", {})
        if isinstance(params, dict):
            for k, v in params.items():
                if isinstance(v, str) and v.startswith("#"):
                    _check_hex(v, f"{ctx}.params.{k}", errors)

        _check_focus(var.get("focus"), ctx, errors)
        _check_colors(var.get("colors"), ctx, errors)
        if "monet" in var and var["monet"] is not None:
            _check_monet(var["monet"], ctx, errors)

        if "osc" in var:
            osc = var["osc"]
            if not isinstance(osc, dict):
                errors.append(f"{ctx}.osc: must be an object")
            else:
                for k in ("y", "amp", "freq", "speed", "width_px"):
                    if not isinstance(osc.get(k), (int, float)):
                        errors.append(f"{ctx}.osc.{k}: must be numeric")
                if isinstance(osc.get("y"), (int, float)) and not (0.0 <= float(osc["y"]) <= 1.0):
                    errors.append(f"{ctx}.osc.y: must be in [0, 1]")

        artworks = var.get("artworks", [])
        if not isinstance(artworks, list):
            errors.append(f"{ctx}.artworks: must be a list")
        else:
            for idx, art in enumerate(artworks):
                actx = f"{ctx}.artworks[{idx}]"
                if not isinstance(art, dict):
                    errors.append(f"{actx}: must be an object")
                    continue
                rel = art.get("file")
                if not isinstance(rel, str) or not rel:
                    errors.append(f"{actx}: missing file")
                else:
                    art_path = (pack_dir / rel).resolve()
                    if not art_path.is_relative_to(pack_dir.resolve()):
                        errors.append(f"{actx}: file escapes pack dir: {rel}")
                    elif not art_path.is_file():
                        errors.append(f"{actx}: artwork file not found: {art_path}")
                _check_focus(art.get("focus"), actx, errors)
                _check_colors(art.get("colors"), actx, errors)
                if "monet" in art and art["monet"] is not None:
                    _check_monet(art["monet"], actx, errors)

    return errors


def validate_profile_file(profile_path: Path, known_packs: dict[str, set[str]], shaders_root: Path | None = None) -> list[str]:
    errors: list[str] = []
    try:
        data = json.loads(profile_path.read_text(encoding="utf-8"))
    except Exception as exc:
        return [f"{profile_path}: invalid JSON ({exc})"]

    if data.get("schema") != 1:
        errors.append(f"{profile_path}: unsupported schema {data.get('schema')!r}")
    rules = data.get("rules")
    if not isinstance(rules, list) or not rules:
        errors.append(f"{profile_path}: rules must be a non-empty list")
        return errors

    for idx, rule in enumerate(rules):
        rctx = f"{profile_path}:rules[{idx}]"
        if not isinstance(rule, dict):
            errors.append(f"{rctx}: must be an object")
            continue
        at = rule.get("at")
        if not isinstance(at, str) or not TIME_RE.match(at):
            errors.append(f"{rctx}: invalid time 'at'={at!r}")
        target = rule.get("target", {})
        pack_id = target.get("pack") if isinstance(target, dict) else None
        var_id = target.get("variant") if isinstance(target, dict) else None
        if pack_id not in known_packs:
            errors.append(f"{rctx}: target pack {pack_id!r} not found")
        elif var_id not in known_packs[pack_id]:
            errors.append(f"{rctx}: target variant {pack_id}:{var_id} not found")

        trans = rule.get("transition", {})
        shader = trans.get("shader") if isinstance(trans, dict) else None
        if shader not in BUILTIN_TRANSITIONS:
            errors.append(f"{rctx}: unknown transition shader {shader!r}")
        elif shaders_root is not None:
            base = shader.split(":", 1)[0]
            if not (shaders_root / "transitions" / f"{base}.frag").is_file():
                errors.append(f"{rctx}: missing transition shader file transitions/{base}.frag")
        dur = trans.get("duration_ms") if isinstance(trans, dict) else None
        if not isinstance(dur, int) or not (100 <= dur <= 15000):
            errors.append(f"{rctx}: invalid duration_ms {dur!r}")

    return errors


def validate_roots(roots: list[Path], shaders_root: Path | None = None) -> list[str]:
    errors: list[str] = []
    known_packs: dict[str, set[str]] = {}
    profiles: list[Path] = []

    for root in roots:
        if not root.exists():
            continue
        for child in sorted(root.iterdir()):
            if not child.is_dir():
                continue
            if child.name == "_profiles":
                profiles.extend(sorted(child.glob("*.json")))
                continue
            pack_file = child / "pack.json"
            if not pack_file.is_file():
                continue
            errs = validate_pack_file(pack_file, shaders_root=shaders_root)
            errors.extend(errs)
            try:
                pdata = json.loads(pack_file.read_text(encoding="utf-8"))
                pid = pdata.get("id")
                if isinstance(pid, str) and isinstance(pdata.get("variants"), dict):
                    known_packs.setdefault(pid, set()).update(pdata["variants"].keys())
            except Exception:
                pass

    for prof in profiles:
        errors.extend(validate_profile_file(prof, known_packs, shaders_root=shaders_root))

    return errors


def main(argv: list[str]) -> int:
    repo_root = Path(__file__).resolve().parent.parent
    args = argv[1:]
    check_shaders = True
    if "--no-shaders" in args:
        check_shaders = False
        args = [a for a in args if a != "--no-shaders"]
    roots = [Path(a) for a in args] if args else [repo_root / "packs", repo_root / "packs-private"]
    shaders_root = (repo_root / "shaders") if check_shaders and (repo_root / "shaders").is_dir() else None
    errors = validate_roots(roots, shaders_root=shaders_root)
    if errors:
        for err in errors:
            print(f"[PACK ERROR] {err}", file=sys.stderr)
        return 1
    print(f"[PACKS OK] Validated {len(roots)} root(s) with 0 errors.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv))
