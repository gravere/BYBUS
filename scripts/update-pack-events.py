"""Merge verified MD8 themed choices into the normal/fixed event index.

Pass a directory containing the game's mirrordungeon-theme-floor-*.json
and mirror-dungeon-{action,personality}-choice-event.json text assets.
No translated captions or game assets are distributed by this tool.
"""
import json
import sys
from pathlib import Path

base = Path(__file__).resolve().parents[1] / "app/src/main/assets/automation"
source = Path(sys.argv[1])
catalog = base / "pack-event-catalog.json"
stages = base / "pack-event-stages.json"


def read(path):
    return json.loads(path.read_text("utf-8-sig"))


def targets(value):
    if isinstance(value, list):
        for child in value:
            yield from targets(child)
    elif isinstance(value, dict):
        for key, child in value.items():
            if key == "nextEventID" and isinstance(child, int) and child > 0:
                yield child
            else:
                yield from targets(child)


data, transitions = read(catalog), read(stages)
packs, links = data["packs"], transitions["links"]
floors = {}
for file in sorted(source.glob("*mirrordungeon-theme-floor-*.json")):
    for row in read(file)["list"]:
        if "mapGenOption" in row:
            assert row["id"] not in floors and str(row["id"]) in packs
            floors[row["id"]] = row
assert len(floors) >= len(packs) - 1  # hidden floor can be a separate resource
special = {}
for pack, floor in sorted(floors.items()):
    key = str(pack)
    for step in floor.get("mapGenSequence", []):
        if step["type"] != "FILL_MAP_BY_THEMEFLOOR_MAPGENOPTION":
            continue
        option = floors[step["numberValue"]]["mapGenOption"]
        assert set(option.get("eventPool", [])) <= set(packs[key]), "refresh base event index first"
        if option.get("specialEventProb", 0) > 0:
            for event in option.get("specialEventPool", []):
                if event not in packs[key]:
                    packs[key].append(event)
                special.setdefault(key, set()).add(event)
    # Fixed floors need independent membership evidence for every special event.
    for event in floor["mapGenOption"].get("specialEventPool", []):
        if event in packs[key] and floor["mapGenOption"].get("specialEventProb", 0) > 0:
            special.setdefault(key, set()).add(event)
data["special"] = {k: sorted(ids) for k, ids in special.items()}
data["scope"] = "MD8 map generation, fixed nodes and specialEventPool with positive probability."
edges = {}
for kind in ("action", "personality"):
    file, = source.glob("*mirror-dungeon-" + kind + "-choice-event.json")
    for event in read(file)["list"]:
        edges.setdefault(event["id"], set()).update(targets(event))
pending = set().union(*packs.values())
seen = set()
while pending:
    event = pending.pop()
    seen.add(event)
    children = edges.get(event, set())
    if children:
        known = links.setdefault(str(event), [])
        known.extend(sorted(children.difference(known)))
    pending.update(set(links.get(str(event), [])) - seen)
for path, doc in [(catalog, data), (stages, transitions)]:
    path.write_text(json.dumps(doc, ensure_ascii=False, separators=(",", ":")) + "\n", "utf-8")
print(len(special), "themed packs,", sum(map(len, packs.values())), "choices,", len(links), "transitions")
