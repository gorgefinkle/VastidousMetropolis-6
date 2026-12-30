#!/usr/bin/env python3
"""Fail-closed policy guard: every successful Metropolis JAR build gets a unique revision."""
from __future__ import annotations

import argparse
import json
import os
import re
import subprocess
import sys
import urllib.error
import urllib.parse
import urllib.request
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
REGISTRY = ROOT / ".github" / "metropolis-jar-revisions.txt"
POM = ROOT / "pom.xml"
PLUGIN_YML = ROOT / "src" / "main" / "resources" / "plugin.yml"
REVISION_PATTERN = re.compile(r"^R[0-9]+(?:\.[0-9]+)*$")
TAG_PREFIX = "metropolis-jar-"
DELIVERED_TAG_PREFIX = "metropolis-jar-delivered-"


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


def repository_slug() -> str:
    slug = os.environ.get("GITHUB_REPOSITORY")
    if slug:
        return slug
    result = subprocess.run(
        ["git", "remote", "get-url", "origin"], cwd=ROOT, text=True,
        stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=False
    )
    if result.returncode != 0:
        raise PolicyError(f"Cannot determine GitHub repository: {result.stderr.strip()}")
    remote = result.stdout.strip()
    match = re.search(r"github\.com[:/]([^/]+/[^/]+?)(?:\.git)?$", remote)
    if not match:
        raise PolicyError(f"Origin is not a supported GitHub remote: {remote}")
    return match.group(1)


def published_release_exists(revision: str) -> bool:
    """Only a published GitHub Release consumes a revision outside the delivered registry."""
    api = os.environ.get("GITHUB_API_URL", "https://api.github.com").rstrip("/")
    url = f"{api}/repos/{repository_slug()}/releases/tags/{urllib.parse.quote(revision, safe='')}"
    headers = {
        "Accept": "application/vnd.github+json",
        "X-GitHub-Api-Version": "2022-11-28",
        "User-Agent": "Metropolis-Revision-Policy",
    }
    token = os.environ.get("GITHUB_TOKEN") or os.environ.get("GH_TOKEN")
    if token:
        headers["Authorization"] = f"Bearer {token}"
    request = urllib.request.Request(url, headers=headers, method="GET")
    try:
        with urllib.request.urlopen(request, timeout=20) as response:
            release = json.loads(response.read().decode("utf-8"))
    except urllib.error.HTTPError as exc:
        if exc.code == 404:
            return False
        raise PolicyError(
            f"Cannot verify whether {revision} has a published GitHub Release "
            f"(HTTP {exc.code}); failing closed."
        ) from exc
    except (OSError, ValueError) as exc:
        raise PolicyError(
            f"Cannot verify the GitHub Release state for {revision}: {exc}; failing closed."
        ) from exc
    return release.get("tag_name") == revision and not release.get("draft", False)


def remote_tag_sha(tag: str) -> str | None:
    result = subprocess.run(
        ["git", "ls-remote", "--exit-code", "origin", f"refs/tags/{tag}"],
        cwd=ROOT, text=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=False
    )
    if result.returncode == 2:
        return None
    if result.returncode != 0:
        raise PolicyError(
            f"Could not inspect GitHub reservation tag {tag}: {result.stderr.strip()}"
        )
    line = next((line for line in result.stdout.splitlines() if line.endswith(f"refs/tags/{tag}")), "")
    return line.split()[0] if line else None


def tag_is_generated_reservation(tag: str, revision: str) -> bool:
    """Recognize only this workflow's annotated reservation tag, not arbitrary user tags."""
    temp_ref = f"refs/metropolis/revision-policy/{revision}"
    fetched = subprocess.run(
        ["git", "fetch", "--no-tags", "origin", f"+refs/tags/{tag}:{temp_ref}"],
        cwd=ROOT, text=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=False
    )
    if fetched.returncode != 0:
        raise PolicyError(
            f"Could not inspect existing tag {tag}: {fetched.stderr.strip()}; failing closed."
        )
    try:
        inspected = subprocess.run(
            ["git", "cat-file", "-p", temp_ref], cwd=ROOT, text=True,
            stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=False
        )
        if inspected.returncode != 0:
            raise PolicyError(f"Could not read existing tag {tag}: {inspected.stderr.strip()}")
        lines = inspected.stdout.splitlines()
        header = "\n".join(lines[:4])
        message = "\n".join(lines[4:]).strip()
        return (
            f"tag {tag}" in header
            and "tagger github-actions[bot] " in header
            and message == f"Successful Metropolis JAR build: {revision}"
        )
    finally:
        subprocess.run(
            ["git", "update-ref", "-d", temp_ref], cwd=ROOT,
            stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=False
        )


def check_unique_revision(revision: str) -> None:
    delivered_tag = DELIVERED_TAG_PREFIX + revision
    if tag_exists(delivered_tag):
        raise PolicyError(
            f"{revision} already has immutable delivered-JAR tag {delivered_tag}. "
            "This revision is permanently retired."
        )
    used = read_registry()
    if revision in used:
        raise PolicyError(
            f"{revision} has already been delivered/recorded as a Metropolis JAR revision. "
            "This revision is permanently retired. Increment the release number before building another JAR."
        )
    tag = TAG_PREFIX + revision
    if tag_exists(tag):
        if published_release_exists(revision):
            raise PolicyError(
                f"{revision} already has a published GitHub Release. This revision is permanently retired."
            )
        if not tag_is_generated_reservation(tag, revision):
            raise PolicyError(
                f"{revision} has an existing non-workflow tag {tag}; it cannot be reclaimed safely."
            )
        print(
            f"RECLAIMABLE: {tag} is only an unpublished workflow reservation; "
            "no delivered registry entry or published release exists."
        )
    elif published_release_exists(revision):
        raise PolicyError(
            f"{revision} already has a published GitHub Release. This revision is permanently retired."
        )


def mark_delivered(revision: str) -> None:
    """Write a permanent marker only after the validated artifact has uploaded."""
    revision = validate_revision(revision)
    build_tag = TAG_PREFIX + revision
    delivered_tag = DELIVERED_TAG_PREFIX + revision
    if not tag_exists(build_tag) or not tag_is_generated_reservation(build_tag, revision):
        raise PolicyError(
            f"Cannot mark {revision} delivered: its generated build reservation is missing or unrecognized."
        )
    if tag_exists(delivered_tag):
        raise PolicyError(f"Delivered marker already exists for {revision}: {delivered_tag}.")
    result = subprocess.run(
        ["git", "rev-parse", f"refs/tags/{build_tag}^{{commit}}"],
        cwd=ROOT, text=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=False
    )
    if result.returncode != 0:
        raise PolicyError(f"Cannot resolve validated source commit from {build_tag}: {result.stderr.strip()}")
    target = result.stdout.strip()
    created = subprocess.run(
        ["git", "-c", "user.name=github-actions[bot]",
         "-c", "user.email=41898282+actions@users.noreply.github.com",
         "tag", "-a", delivered_tag, target, "-m", f"Delivered Metropolis JAR: {revision}"],
        cwd=ROOT, text=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=False
    )
    if created.returncode != 0:
        raise PolicyError(f"Could not create delivered marker {delivered_tag}: {created.stderr.strip()}")
    pushed = subprocess.run(
        ["git", "push", "origin", f"refs/tags/{delivered_tag}"],
        cwd=ROOT, text=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=False
    )
    if pushed.returncode != 0:
        subprocess.run(["git", "tag", "-d", delivered_tag], cwd=ROOT,
                       stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=False)
        raise PolicyError(f"Could not publish delivered marker {delivered_tag}: {pushed.stderr.strip()}")
    print(f"DELIVERED {revision}: immutable marker {delivered_tag} now prevents reuse.")


def reserve_revision(revision: str) -> None:
    check_unique_revision(revision)
    tag = TAG_PREFIX + revision
    old_tag_sha = remote_tag_sha(tag)
    target = os.environ.get("GITHUB_SHA")
    if not target:
        result = subprocess.run(
            ["git", "rev-parse", "HEAD"], cwd=ROOT, text=True,
            stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=False
        )
        if result.returncode != 0:
            raise PolicyError(f"Cannot resolve source commit for revision tag: {result.stderr.strip()}")
        target = result.stdout.strip()

    # A stale workflow reservation is replaceable only after check_unique_revision()
    # proved it is the Actions bot's own annotation and no published release exists.
    local_tag = subprocess.run(
        ["git", "tag", "--list", tag], cwd=ROOT, text=True,
        stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=False
    )
    if local_tag.returncode != 0:
        raise PolicyError(f"Could not inspect local tag state: {local_tag.stderr.strip()}")
    if local_tag.stdout.strip():
        subprocess.run(
            ["git", "tag", "-d", tag], cwd=ROOT,
            stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=False
        )

    created = subprocess.run(
        ["git", "-c", "user.name=github-actions[bot]",
         "-c", "user.email=41898282+github-actions[bot]@users.noreply.github.com",
         "tag", "-a", tag, target, "-m", f"Successful Metropolis JAR build: {revision}"],
        cwd=ROOT, text=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=False
    )
    if created.returncode != 0:
        raise PolicyError(
            f"Could not create reservation tag {tag}: {created.stderr.strip()}. "
            "No JAR artifact may be uploaded."
        )

    push = ["git", "push"]
    if old_tag_sha:
        push.append(f"--force-with-lease=refs/tags/{tag}:{old_tag_sha}")
    push.extend(["origin", f"refs/tags/{tag}"])
    pushed = subprocess.run(
        push, cwd=ROOT, text=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=False
    )
    if pushed.returncode != 0:
        subprocess.run(["git", "tag", "-d", tag], cwd=ROOT, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
        raise PolicyError(
            f"Could not reserve {revision} on GitHub (the tag may have changed during this build). "
            "The artifact must not be uploaded. Details: {pushed.stderr.strip()}"
        )

    if old_tag_sha:
        print(f"RECLAIMED unpublished reservation {tag}; replaced it with the successful {revision} source.")
    else:
        print(f"RESERVED {revision} with immutable GitHub tag {tag}. This number is now consumed.")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--mode", choices=("check", "reserve", "mark-delivered"), default="check")
    args = parser.parse_args()
    try:
        revision = read_build_revision()
        ensure_git_remote()
        if args.mode == "check":
            check_unique_revision(revision)
            print(f"PASS: {revision} is unused and available for one successful JAR build.")
        elif args.mode == "reserve":
            reserve_revision(revision)
        else:
            mark_delivered(revision)
        return 0
    except PolicyError as exc:
        print(f"METROPOLIS JAR RELEASE POLICY VIOLATION: {exc}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
