#!/usr/bin/env python3
"""Builds the plugin's boss table from the source files in data/bosses/.

Each source entry is one fightable form of a boss, with stats copied from the OSRS Wiki
infobox. This script checks them, works out each form's ranking mode and whether luck can be
calculated against it, and writes:

  src/main/resources/com/runeparser/monsters.json   read by the plugin
  BOSSES.md                                        the same table for people
  ../runeparser-site/server/bosses.json            the rankings server's list, when its project is next to this one

Run from the project root:  python tools/build_boss_table.py
"""
import json
import os
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SOURCES = ["gwd_wildy", "slayer_world", "dt2_varlamore", "minigame", "raids", "fractured_archive"]
OUT_JSON = os.path.join(ROOT, "src", "main", "resources", "com", "runeparser", "monsters.json")
OUT_MD = os.path.join(ROOT, "BOSSES.md")
OUT_SERVER = os.path.join(os.path.dirname(ROOT), "runeparser-site", "server", "bosses.json")

NUMBERS = ["hitpoints", "defenceLevel", "magicLevel", "dstab", "dslash", "dcrush", "dmagic", "dlight", "dstandard", "dheavy"]
RAIDS = {"Chambers of Xeric", "Theatre of Blood", "Tombs of Amascut", "The Fractured Archive"}
# Mechanics that change the damage you actually deal, so luck against the plain stats would be wrong
NO_LUCK_WORDS = ["party size", "number of players", "damage reduction", "halves damage", "invulnerable", "immune",
                 "protects against", "less damage", "more damage", "damage a hit"]
CATEGORY_ORDER = ["World", "God Wars Dungeon", "Wilderness", "Slayer", "Dagannoth Kings", "Desert Treasure II",
                  "Varlamore", "Barrows", "Minigame", "Quest", "Chambers of Xeric", "Theatre of Blood", "Tombs of Amascut",
                  "The Fractured Archive"]


def mode_of(entry):
    """The difficulty a kill is ranked in, separate from the boss's phases or forms."""
    variant = entry.get("variant") or ""
    if "Awakened" in variant:
        return "Awakened"
    if variant == "Quest":
        # The quest's own versions (Desert Treasure II, Mad Angel), mostly weaker, with NPC ids of their own
        return "Quest"
    if entry["category"] == "Theatre of Blood":
        for mode in ("Entry mode", "Hard mode", "Normal mode"):
            if variant.startswith(mode):
                return mode
    if entry["category"] == "Chambers of Xeric":
        return "Challenge Mode" if "Challenge Mode" in variant else "Normal mode"
    return None


# Scaling that changes defence, armour or the damage a boss takes, so not even setup DPS can be worked
# out; hitpoints that scale with the party don't matter for it
NO_DPS_WORDS = ["damage reduction", "halves damage", "less damage", "protects against", "stats scale", "damage a hit",
                "defence changes"]
# Raids whose monsters' defence scales in ways the table doesn't hold. ToA's raid level scaling is
# worked out by the plugin (DamageCalculator.raidDefenceRoll); CoX scales with the party's levels.
NO_DPS_RAIDS = ["Chambers of Xeric"]


def dps_supported(entry):
    if entry.get("immune"):
        return False
    if entry["category"] in NO_DPS_RAIDS:
        return False
    if entry["defenceLevel"] == 0 and entry["hitpoints"] == 0:
        # No combat stats on the wiki (the Wardens' core, Het's seal)
        return False
    scaling = (entry.get("scaling") or "").lower()
    return not any(word in scaling for word in NO_DPS_WORDS)


def luck_supported(entry):
    if entry["category"] in RAIDS:
        return False
    scaling = (entry.get("scaling") or "").lower()
    return not any(word in scaling for word in NO_LUCK_WORDS)


def check(entry, source):
    where = "%s: %s (%s)" % (source, entry.get("name"), entry.get("variant"))
    problems = []
    if not entry.get("ids") or not all(isinstance(i, int) for i in entry["ids"]):
        problems.append("no ids")
    for key in NUMBERS:
        if not isinstance(entry.get(key), int):
            problems.append("%s is %r" % (key, entry.get(key)))
    if entry.get("category") not in CATEGORY_ORDER:
        problems.append("unknown category %r" % entry.get("category"))
    return ["%s: %s" % (where, p) for p in problems]


def main():
    entries, problems = [], []
    for source in SOURCES:
        with open(os.path.join(ROOT, "data", "bosses", source + ".json"), encoding="utf-8") as f:
            for entry in json.load(f):
                problems += check(entry, source)
                entries.append(entry)
    if problems:
        print("\n".join(problems))
        sys.exit(1)

    out, seen_ids, shared = [], {}, []
    for e in entries:
        row = {"name": e["name"]}
        if e.get("boss") and e["boss"] != e["name"]:
            row["boss"] = e["boss"]
        for key in ("variant",):
            if e.get(key):
                row[key] = e[key]
        mode = mode_of(e)
        if mode:
            row["mode"] = mode
        row["category"] = e["category"]
        row["ids"] = e["ids"]
        row["size"] = e.get("size") or 1
        for key in NUMBERS:
            row[key] = e[key]
        # From tools/fetch_wiki_stats.py: magicAttackBonus and flatArmour, for the few that have them.
        # minDefence: special attacks can't lower defence further (OSRS Wiki DPS calculator);
        # magicDefenceLevel: for the few that defend against magic with another level than Magic;
        # immune: why attacks on this form do nothing
        # defenceFollows: the form whose hitpoints decide the defence (defenceLevelAtZeroHp) of all of them;
        # freshStats: it starts with its own stats, whatever special attacks took off the phase before;
        # shout: what it says when this phase starts, where the NPC id stays the same;
        # armourGrowsWith: the NPC whose lost hitpoints add to this one's flat armour
        for key in ("defenceLevelAtZeroHp", "defenceFollows", "freshStats", "shout", "minDefence", "magicDefenceLevel",
                    "magicAttackBonus", "flatArmour", "armourGrowsWith", "immune"):
            if e.get(key) is not None:
                row[key] = e[key]
        row["attributes"] = e.get("attributes") or []
        if e.get("xpBonus") is not None:
            # Combat XP bonus in percent, from tools/fetch_wiki_stats.py
            row["xpBonus"] = e["xpBonus"]
        if e.get("scaling"):
            row["scaling"] = e["scaling"]
        if e.get("endsFight") is False:
            # A phase that "dies" before the fight is over (the Wardens' Obelisk)
            row["endsFight"] = False
        if not luck_supported(e):
            row["luck"] = False
        if not dps_supported(e):
            row["dps"] = False
        for npc_id in e["ids"]:
            if npc_id in seen_ids:
                shared.append((npc_id, seen_ids[npc_id], "%s (%s)" % (e["name"], e.get("variant"))))
            else:
                seen_ids[npc_id] = "%s (%s)" % (e["name"], e.get("variant"))
        out.append(row)

    with open(OUT_JSON, "w", encoding="utf-8", newline="\n") as f:
        f.write("[\n" + ",\n".join("\t" + json.dumps(r, ensure_ascii=False) for r in out) + "\n]\n")

    write_markdown(out, shared)
    write_server_bosses(out)
    print("%d forms of %d bosses, %d NPC ids (%d ids shared between forms; the first form listed is used)"
          % (len(out), len({r.get('boss', r['name']) for r in out}), len(seen_ids), len(shared)))


def write_server_bosses(rows):
    """
    Every boss and mode the rankings server takes kills of, with the raid it's in, the category the site lists
    it under and, for its checks, the least hitpoints a solo kill takes off. There's no number for raids and bosses whose hitpoints depend on
    the number of players, nor for the Nightmares, whose totems do much of the damage.
    """
    bosses = {}
    # Boss -> [the file name of its picture on the OSRS Wiki, how wide that is]; the site draws a letter for the others
    with open(os.path.join(ROOT, "data", "boss_pictures.json"), encoding="utf-8") as f:
        pictures = json.load(f)
    for r in rows:
        key = (r.get("boss", r["name"]), r.get("mode"))
        known = bosses.setdefault(key, {"boss": key[0], "mode": key[1], "raid": r["category"] if r["category"] in RAIDS else None,
                                        "category": r["category"], "hitpoints": None, "picture": pictures.get(key[0])})
        if (r["category"] in RAIDS or r["hitpoints"] <= 0 or "number of players" in r.get("scaling", "")
                or "Nightmare" in r["name"]):
            continue
        known["hitpoints"] = min(r["hitpoints"], known["hitpoints"] or r["hitpoints"])
    if not os.path.isdir(os.path.dirname(OUT_SERVER)):
        print("The rankings server's project isn't next to this one: its bosses.json isn't updated")
        return
    lines = [json.dumps(b, ensure_ascii=False) for _, b in sorted(bosses.items(), key=lambda item: (item[0][0], item[0][1] or ""))]
    with open(OUT_SERVER, "w", encoding="utf-8", newline="\n") as f:
        f.write("[\n" + ",\n".join("\t" + line for line in lines) + "\n]\n")


def write_markdown(rows, shared):
    lines = [
        "# Bosses",
        "",
        "Every boss RuneParser has stats for, generated by `tools/build_boss_table.py` from `data/bosses/`",
        "(stats from the OSRS Wiki). Edit the source files and rerun the script; don't edit this file.",
        "",
        "Kills of bosses that aren't listed here are still logged (time, damage, DPS, timeline) when the",
        "game sends a kill count message; only setup DPS and luck need the stats below.",
        "",
        "- **Mode**: the difficulty a kill is ranked in (Quest, Awakened, Entry/Normal/Hard mode, Challenge Mode).",
        "  Forms without a mode are phases of the same fight.",
        "- **Setup DPS**: whether what your gear averages per attack can be worked out. Not when defence,",
        "  armour or damage taken change in ways the table doesn't hold (CoX, damage reduction); hitpoints",
        "  that scale with the party don't matter, and the plugin works out ToA's raid level scaling.",
        "- **Luck**: whether luck can be worked out too. Not for raids or bosses whose hitpoints or damage",
        "  taken change.",
        "",
    ]
    by_category = {}
    for r in rows:
        by_category.setdefault(r["category"], []).append(r)
    for category in CATEGORY_ORDER:
        if category not in by_category:
            continue
        lines += ["## " + category, "",
                  "| Boss | Form | Mode | NPC ids | HP | Def | Setup DPS | Luck | Notes |",
                  "|---|---|---|---|---|---|---|---|---|"]
        for r in by_category[category]:
            boss = r.get("boss", r["name"])
            name = boss if boss == r["name"] else "%s: %s" % (boss, r["name"])
            defence = str(r["defenceLevel"])
            if "defenceLevelAtZeroHp" in r:
                defence += "-%d" % r["defenceLevelAtZeroHp"]
            lines.append("| %s | %s | %s | %s | %d | %s | %s | %s | %s |" % (
                name, r.get("variant", ""), r.get("mode", ""), ", ".join(map(str, r["ids"])), r["hitpoints"],
                defence, "no" if r.get("dps") is False else "yes", "no" if r.get("luck") is False else "yes",
                r.get("scaling", "")))
        lines.append("")

    lines += ["## Shared NPC ids", "",
              "Some forms use the same NPC id (normal and Awakened DT2 bosses, enrage phases, CoX normal and",
              "Challenge Mode). The plugin uses the first form listed until it can tell them apart.", ""]
    for npc_id, first, other in shared:
        lines.append("- %d: %s, also %s" % (npc_id, first, other))
    lines.append("")

    with open(OUT_MD, "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(lines))


if __name__ == "__main__":
    main()
