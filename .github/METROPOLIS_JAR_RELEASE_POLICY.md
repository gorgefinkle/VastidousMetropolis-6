# Metropolis JAR revision policy

This repository enforces **one successful JAR build per release revision**.

## Non-negotiable rule

- Every JAR that passes validation and is eligible for upload must have a release revision never used by any earlier successful build.
- A release revision is single-use. Once a successful build reserves it, it is permanently retired.
- Do not rebuild, repackage, correct, replace, re-upload, or re-release a JAR using the same revision, even when the source change is small or the previous artifact has a defect.
- Increment the revision before changing Maven/plugin metadata or producing another JAR. The Maven `pom.xml` version and `plugin.yml` version must match.
- Failed builds that do not reach the reservation step do not consume a number.
- If reservation succeeds but artifact upload subsequently fails, the number remains consumed. Use a new revision; never delete or move the reservation tag.

## Enforcement

1. `QA/ReleasePolicy/check_unique_jar_revision.py --mode check` runs before compilation. It rejects revisions in the permanent historical registry or an existing GitHub reservation tag.
2. After compilation and all acceptance checks pass, but **before any JAR artifact is uploaded**, `--mode reserve` creates and pushes an annotated tag named `metropolis-jar-R<n>` (or `metropolis-jar-R<n.n>`). The push is non-force and atomic: concurrent builds using the same number cannot both reserve it.
3. Upload/publish steps must depend on successful reservation. A reservation conflict is a hard build failure and must prevent artifact upload.
4. The registry is a permanent historical seed. New successful build numbers are recorded by immutable Git tags. Never remove a registry entry or reservation tag.

## Historical seed

The registry was populated from the distinct Metropolis revision identifiers found across successful GitHub Actions runs in this repository as of 2026-12-29. It intentionally includes successful build/validation workflows conservatively, not just GitHub Releases. It includes R128, which is retired and cannot be built or uploaded again.
