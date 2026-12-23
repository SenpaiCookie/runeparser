#!/usr/bin/env python3
"""Adds what the wiki's monster infoboxes know beyond the hand-copied stats to data/bosses/.

  xpBonus           combat XP bonus in percent. The plugin knows from it how much XP a point of damage gives
                    (5 1/3 per damage for melee and ranged, times 1 + bonus), and from that which hitsplats
                    on a tick are really yours.
  magicAttackBonus  only where it's above the boss's Magic level: the twisted bow uses the higher of the two.
  flatArmour        taken off every melee and ranged hit after the roll; negative when it adds damage.

Looked up by NPC id, since versions of a boss can differ (Scurrius solo +20% XP, group +42.5%).

Run from the project root, then rebuild the table:
  python tools/fetch_wiki_stats.py
  python tools/build_boss_table.py
"""
import json
import os
import sys
import time
import urllib.parse
import urllib.request

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SOURCES = ["gwd_wildy", "slayer_world", "dt2_varlamore", "minigame", "raids", "fractured_archive"]
API_URL = "https://oldschool.runescape.wiki/api.php"
# The wiki asks API users to say who they are
USER_AGENT = "osrs-boss-table-builder (monster stats lookup)"
FIELDS = ["experience_bonus", "magic_attack_bonus", "flat_armour"]
BATCH = 25


def bucket(query):
    url = API_URL + "?" + urllib.parse.urlencode({"action": "bucket", "format": "json", "query": query})
    request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
    with urllib.request.urlopen(request, timeout=20) as response:
        data = json.load(response)
    if "error" in data:
        raise RuntimeError(data["error"])
    return data.get("bucket", [])


def versions_by_id(ids):
    """NPC id -> its versions on the wiki: some share ids (post-quest and Awakened Vardorvis)."""
    found = {}
    ids = sorted(ids)
    select = ",".join("'%s'" % field for field in ["id", "version_anchor"] + FIELDS)
    for i in range(0, len(ids), BATCH):
        batch = ids[i:i + BATCH]
        conditions = ",".join("{'id','%d'}" % npc_id for npc_id in batch)
        rows = bucket("bucket('infobox_monster').select(%s).where(bucket.Or(%s)).run()" % (select, conditions))
        for row in rows:
            row_ids = row.get("id") or []
            for npc_id in (row_ids if isinstance(row_ids, list) else [row_ids]):
                try:
                    npc_id = int(npc_id)
                except (TypeError, ValueError):
                    continue
                if npc_id in batch:
                    found.setdefault(npc_id, []).append(row)
        time.sleep(0.5)  # be gentle with the wiki
    return found


def version_of(entry, versions_of):
    """
    The wiki version that is this form: when versions share an id, the one named like the form's
    variant ("Awakened"), else post-quest over the quest version, else the first.
    """
    versions = [v for i in entry["ids"] for v in versions_of.get(i, [])]
    variant = (entry.get("variant") or "").lower()
    names = [((v.get("version_anchor") or "").lower(), v) for v in versions]
    # Exactly named first: "Quest" is also inside "Post-quest"
    for fits in (lambda name: name == variant,
                 lambda name: variant and (name in variant or variant in name),
                 lambda name: name == "post-quest"):
        for name, version in names:
            if name and fits(name):
                return version
    return versions[0] if versions else {}


def apply(entry, version):
    """Sets what the wiki knows on the entry and takes away what it no longer says."""
    def number(field):
        value = version.get(field)
        return value if isinstance(value, (int, float)) else None

    attack_bonus = number("magic_attack_bonus")
    values = {
        "xpBonus": number("experience_bonus"),
        "magicAttackBonus": attack_bonus if attack_bonus and attack_bonus > entry["magicLevel"] else None,
        # What it starts with, for one whose armour grows during the fight: the wiki has that in its text
        "flatArmour": number("flat_armour") or (entry.get("flatArmour") if entry.get("armourGrowsWith") else None),
    }
    for key, value in values.items():
        if value is None:
            entry.pop(key, None)
        else:
            entry[key] = value


def main():
    files = {}
    ids = set()
    for name in SOURCES:
        path = os.path.join(ROOT, "data", "bosses", name + ".json")
        with open(path, encoding="utf-8") as f:
            entries = json.load(f)
        files[path] = entries
        for entry in entries:
            ids.update(entry["ids"])

    versions = versions_by_id(ids)
    missing = []
    for path, entries in files.items():
        for entry in entries:
            version = version_of(entry, versions)
            if not version:
                missing.append("%s (%s)" % (entry["name"], entry.get("variant")))
            apply(entry, version)
        # Same layout as before: one form per line
        with open(path, "w", encoding="utf-8", newline="\n") as f:
            f.write("[\n" + ",\n".join("  " + json.dumps(e, separators=(",", ":"), ensure_ascii=False) for e in entries) + "\n]\n")

    print("Found %d of %d NPC ids on the wiki" % (len([i for i in ids if i in versions]), len(ids)))
    if missing:
        print("Not on the wiki by id: " + ", ".join(missing))


if __name__ == "__main__":
    sys.exit(main())
