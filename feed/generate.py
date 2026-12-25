"""Build the language-neutral Android schedule from checked numeric inputs."""
import csv
from datetime import date, timedelta
import json
from pathlib import Path
import re
import sys

ROOT = Path(__file__).resolve().parent
KINDS = dict(c="conversation", f="follow", m="study", t="talk",
             e="explain", d="discussion", h="chairman")


def build(rows, revision):
    if revision < 1:
        raise ValueError("Invalid revision")
    weeks = []
    previous = None
    for monday, ministry, living in rows:
        day = date.fromisoformat(monday)
        if day.weekday() or (previous and day - previous != timedelta(days=7)):
            raise ValueError(f"Expected consecutive Mondays at {day}")
        previous = day
        items = []
        week = dict(monday=monday, status="scheduled", items=items)
        weeks.append(week)
        if ministry == "none" and not living:
            week["status"] = "noMeeting"
            continue

        def add(kind, minutes, counsel=False):
            items.append(dict(kind=kind, seconds=minutes * 60, counsel=counsel))

        add("opening", 1)
        add("treasures", 10)
        add("gems", 10)
        add("reading", 4, True)
        if not 1 <= len(ministry.split()) <= 6:
            raise ValueError(f"Missing or excessive items at {day}")
        for cell in ministry.split():
            if not re.fullmatch("[cfmtedh][1-9][0-9]?", cell):
                raise ValueError(f"Review ministry item at {day}")
            add(KINDS[cell[0]], int(cell[1:]), cell[0] not in "dh")
        add("break", 0)
        lengths = [int(n) for n in living.split()]
        if sum(lengths) != 15 or min(lengths) <= 0:
            raise ValueError(f"Check living section at {day}")
        for n in lengths:
            add("living", n)
        add("bibleStudy", 30)
        add("closing", 3)
        total = sum(i["seconds"] for i in items) // 60
        if not 80 <= total <= 90:
            raise ValueError(f"Review timings at {day}")
        if total != 85:
            print(f"Check {day}: {total} timed minutes", file=sys.stderr)
    if not weeks:
        raise ValueError("No data")
    return dict(schemaVersion=1, revision=revision, weeks=weeks)


if __name__ == "__main__":
    with (ROOT / "weeks.csv").open() as source:
        rows = csv.reader(source)
        if next(rows) != ["monday", "ministry", "living"]:
            raise ValueError("Unexpected columns")
        data = build(rows, int(sys.argv[1]))
    target = ROOT / "v1/feed.json"
    target.parent.mkdir(exist_ok=True)
    tmp = target.with_suffix(".tmp")
    tmp.write_text(json.dumps(data, separators=(",", ":")) + "\n")
    tmp.replace(target)
