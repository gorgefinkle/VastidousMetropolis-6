#!/usr/bin/env python3
"""Reject the exact watchdog-seed plan when synchronous generation exceeds the safety budget."""
from __future__ import annotations
import re
import sys
from pathlib import Path

MAX_PRODUCTION_CRITICAL_MS = 55_000

def main() -> None:
    if len(sys.argv) != 2:
        raise SystemExit("usage: check_r111_watchdog_timing.py <road-audit-report>")
    report_path = Path(sys.argv[1])
    if not report_path.is_file():
        raise SystemExit(f"FAIL R111 watchdog timing: missing report {report_path}")
    report = report_path.read_text(encoding="utf-8")
    match = re.search(
        r'R109-watchdog-crash-seed seed=.*?\n\s+timingMs[^\n]*productionCritical=(\d+)',
        report,
        re.DOTALL,
    )
    if not match:
        raise SystemExit("FAIL R111 watchdog timing: exact crash-seed productionCritical timing is missing")
    elapsed_ms = int(match.group(1))
    if elapsed_ms > MAX_PRODUCTION_CRITICAL_MS:
        raise SystemExit(
            f"FAIL R111 watchdog timing: synchronous layout path took {elapsed_ms} ms; "
            f"required <= {MAX_PRODUCTION_CRITICAL_MS} ms to retain watchdog headroom"
        )
    print(
        f"PASS R111 watchdog timing: exact crash-seed synchronous layout path "
        f"{elapsed_ms} ms (limit {MAX_PRODUCTION_CRITICAL_MS} ms)."
    )

if __name__ == "__main__":
    main()
