#!/usr/bin/env python3
"""Regression checks for grounded fixtures and storage in research greenhouses."""

from pathlib import Path

source = Path("src/main/java/ch/k42/metropolis/grid/urbanGrid/farm/FarmGreenhouse.java").read_text()

# FarmGreenhouse.put(p, u, v, dy, id, data): assert each research-room
# fixture's vertical coordinate is 1 or 2, never derived from building width.
assert "this.put(p, u, 1, 1, PLANKS, 1);" in source
assert "this.put(p, u, width - 2, 1, PLANKS, 1);" in source
assert "this.put(p, u, 2, 1, 58, 0);" in source
assert "this.put(p, u, width - 2, 2, 47, 0);" in source

# Cauldron and torch are placed one block above the floor at the central aisle.
assert "this.put(p, start + 3, half, 1, FarmPainter.CAULDRON, 3);" in source
assert "this.put(p, start + 5, half, 1, FarmPainter.TORCH, 5);" in source

# Reject the exact argument-order mistakes that caused the floating props.
assert "this.put(p, u, 1, width - 2, PLANKS, 1);" not in source
assert "this.put(p, u, 2, width - 2, 47, 0);" not in source
assert "this.put(p, start + 3, 1, half, FarmPainter.CAULDRON, 3);" not in source
assert "this.put(p, start + 5, 1, half, FarmPainter.TORCH, 5);" not in source

# Keep the repair scoped to the research greenhouse's own interior frame.
assert "private void paintResearchRoom(" in source
assert "private int wx(int u, int v)" in source
assert "private int wz(int u, int v)" in source

print("PASS: research greenhouse counters, bookshelf, cauldron and torch use floor-relative heights.")
print("PASS: no width/half-width coordinate is accidentally used as a vertical offset.")
