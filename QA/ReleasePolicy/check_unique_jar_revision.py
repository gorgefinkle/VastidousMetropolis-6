#!/usr/bin/env python3
"""Fail-closed policy guard: every successful Metropolis JAR build gets a unique revision."""
from __future__ import annotations

import argparse
import os
import re
import subprocess
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
REGISTRY = ROOT / ".github" / "metropolis-jar-revisions.txt"
POM = ROOT / "pom.xml"
PLUGIN_YML = ROOT / "src" / "main" / "resources" / "plugin.yml"
REVISION_PATTERN = re.compile(r"^R[0-9]+(?:\.[0-9]+)*$")
TAG_PREFIX = "metropolis-jar-"


class PolicyError(RuntimeError):
    pass


def validate_revision(revision: str) -> str:
    value = revision.strip()
    if not REVISION_PATTERN.fullmatch(value):
        raise PolicyError(
            f"Invalid Metropolis release revision {value!r}. Expected R<number> or R<number>.<number>."
        )
    return value


def read_build_revision(pom_path: Path = POM, plugin_path: Path = PLUGIN_YML) -> str:
    try:
        root = ET.parse(pom_path).getroot()
    except (ET.ParseError, OSError) as exc:
        raise PolicyError(f"Cannot read Maven project version from {pom_path}: {exc}") from exc

    namespace = {"m": "http://maven.apache.org/POM/4.0.0"}
    pom_version = root.findtext("m:version", namespaces=namespace)
    if not pom_version:
        raise PolicyError(f"{pom_path} has no direct project <version>.")

    try:
        plugin_text = plugin_path.read_text(encoding="utf-8")
    except OSError as exc:
        raise PolicyError(f"Cannot read plugin version from {plugin_path}: {exc}") from exc

    matches = re.findall(r"(?m)^version:\s*['\"]?([^\s'\"#]+)", plugin_text)
    if len(matches) != 1:
        raise PolicyError(f"{plugin_path} must contain exactly one top-level version field; found {len(matches)}.")

    pom_revision = validate_revision(pom_version)
    plugin_revision = validate_revision(matches[0])
    if pom_revision != plugin_revision:
        raise PolicyError(
            f"Version mismatch: pom.xml={pom_revision}, plugin.yml={plugin_revision}. "
            "No JAR may be built until they match."
        )
    return pom_revision


def read_registry(path: Path = REGISTRY) -> set[str]:
    try:
        lines = path.read_text(encoding="utf-8").splitlines()
    except OSError as exc:
        raise PolicyError(f"Cannot read the permanent JAR revision registry {path}: {exc}") from exc

    used: set[str] = set()
    for number, raw in enumerate(lines, start=1):
        value = raw.strip()
        if not value or value.startswith("#"):
            continue
        revision = validate_revision(value)
        if revision in used:
            raise PolicyError(f"Registry contains duplicate revision {revision} at line {number}.")
        used.add(revision)
    return used


def ensure_git_remote() -> None:
    result = subprocess.run(
        ["git", "remote", "get-url", "origin"],
        cwd=ROOT, text=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=False
    )
    if result.returncode != 0:
        raise PolicyError(
            "Cannot verify the GitHub revision tags because this checkout has no origin remote. "
            "Failing closed rather than risk producing a duplicate JAR."
        )


def tag_exists(tag: str) -> bool:
    local = subprocess.run(
        ["git", "tag", "--list", tag],
        cwd=ROOT, text=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=False
    )
    if local.returncode != 0:
        raise PolicyError(f"Could not inspect local Git tags: {local.stderr.strip()}")
    if local.stdout.strip():
        return True

    remote = subprocess.run(
        ["git", "ls-remote", "--exit-code", "origin", f"refs/tags/{tag}"],
        cwd=ROOT, text=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=False
    )
    if remote.returncode == 0:
        return bool(remote.stdout.strip())
    if remote.returncode == 2:
        return False
    raise PolicyError(
        "Could not query GitHub for previously reserved JAR revisions; "
        f"refusing to continue. git ls-remote returned {remote.returncode}: {remote.stderr.strip()}"
    )


def check_unique_revision(revision: str) -> None:
    used = read_registry()
    if revision in used:
        raise PolicyError(
            f"{revision} has already been used by a successful Metropolis build. "
            "This revision is permanently retired. Increment the release number before building another JAR."
        )
    tag = TAG_PREFIX + revision
    if tag_exists(tag):
        raise PolicyError(
            f"{revision} is already reserved by immutable Git tag {tag}. "
            "This revision is permanently retired. Increment the release number."
        )


def reserve_revision(revision: str) -> None:
    check_unique_revision(revision)
    tag = TAG_PREFIX + revision
    target = os.environ.get("GITHUB_SHA")
    if not target:
        result = subprocess.run(
            ["git", "rev-parse", "HEAD"], cwd=ROOT, text=True,
            stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=False
        )
        if result.returncode != 0:
            raise PolicyError(f"Cannot resolve source commit for revision tag: {result.stderr.strip()}")
        target = result.stdout.strip()

    created = subprocess.run(
        ["git", "-c", "user.name=github-actions[bot]",
         "-c", "user.email=41898282+github-actions[bot]@users.noreply.github.com",
         "tag", "-a", tag, target, "-m", f"Successful Metropolis JAR build: {revision}"],
        cwd=ROOT, text=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=False
    )
    if created.returncode != 0:
        raise PolicyError(
            f"Could not create immutable reservation tag {tag}: {created.stderr.strip()}. "
            "No JAR artifact may be uploaded."
        )

    pushed = subprocess.run(
        ["git", "push", "origin", f"refs/tags/{tag}"],
        cwd=ROOT, text=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=False
    )
    if pushed.returncode != 0:
        subprocess.run(["git", "tag", "-d", tag], cwd=ROOT, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
        raise PolicyError(
            f"Could not reserve {revision} on GitHub (another build may have claimed it). "
            "The artifact must not be uploaded. Use a new revision. Details: {pushed.stderr.strip()}"
        )

    print(f"RESERVED {revision} with immutable GitHub tag {tag}. This number can never be used again.")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--mode", choices=("check", "reserve"), default="check")
    args = parser.parse_args()
    try:
        revision = read_build_revision()
        ensure_git_remote()
        if args.mode == "check":
            check_unique_revision(revision)
            print(f"PASS: {revision} is unused and available for one successful JAR build.")
        else:
            reserve_revision(revision)
        return 0
    except PolicyError as exc:
        print(f"METROPOLIS JAR RELEASE POLICY VIOLATION: {exc}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
