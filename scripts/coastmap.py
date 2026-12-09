"""Pack Natural Earth coastlines into the map screen's asset, coast.bin.

    python3 coastmap.py land-110m.json land-50m.json land-10m.json ../tool/src/main/assets/coast.bin

The inputs are world-atlas TopoJSON (Natural Earth, public domain):
https://cdn.jsdelivr.net/npm/world-atlas@2.0.2/land-110m.json (and -50m, -10m).
The arcs of a land-only topology are exactly the coastlines, so each becomes a polyline.

Format, little-endian, coarsest level first:
    int32 levels
    per level: int32 lines
        per line: uint16 n, int32 lon0, int32 lat0, then n-1 pairs of int16 (dlon, dlat)
Coordinates are in 1e-4 degrees. A step too long for an int16 is cut into shorter ones, and a line
is split where it crosses the antimeridian, so the reader can draw every line as is, and every
MAX_POINTS points, so its bounding boxes are tight enough to skip lines off screen.
"""
import json
import struct
import sys

UNIT = 1e-4
MAX_POINTS = 256  # short pieces, so the map can skip the ones off screen


def arcs(path):
    topo = json.load(open(path))
    (sx, sy), (tx, ty) = topo["transform"]["scale"], topo["transform"]["translate"]
    for arc in topo["arcs"]:
        x = y = 0
        line = []
        for dx, dy in arc:
            x, y = x + dx, y + dy
            line.append((round((x * sx + tx) / UNIT), round((y * sy + ty) / UNIT)))
        yield line


def split(line):
    """Pieces of a line that each fit the format."""
    piece = [line[0]]
    for prev, p in zip(line, line[1:]):
        dlon, dlat = p[0] - prev[0], p[1] - prev[1]
        if abs(dlon) > 180 / UNIT:  # across the antimeridian
            if len(piece) > 1:
                yield piece
            piece = [p]
            continue
        # A long straight edge is cut into steps an int16 can hold.
        steps = max(1, -(-max(abs(dlon), abs(dlat)) // 32767))
        for k in range(1, steps + 1):
            if len(piece) == MAX_POINTS:
                yield piece
                piece = [piece[-1]]
            piece.append((prev[0] + dlon * k // steps, prev[1] + dlat * k // steps))
    if len(piece) > 1:
        yield piece


def main():
    *inputs, out = sys.argv[1:]
    body = [struct.pack("<i", len(inputs))]
    for path in inputs:
        lines = []
        for arc in arcs(path):
            # Drop repeated points, which quantising can make.
            arc = [p for i, p in enumerate(arc) if i == 0 or p != arc[i - 1]]
            if len(arc) > 1:
                lines.extend(split(arc))
        body.append(struct.pack("<i", len(lines)))
        for line in lines:
            body.append(struct.pack("<Hii", len(line), *line[0]))
            body.append(b"".join(struct.pack("<hh", b[0] - a[0], b[1] - a[1]) for a, b in zip(line, line[1:])))
        print(f"{path}: {len(lines)} lines, {sum(map(len, lines))} points")
    data = b"".join(body)
    open(out, "wb").write(data)
    print(f"{out}: {len(data) / 1e6:.2f} MB")


if __name__ == "__main__":
    main()
