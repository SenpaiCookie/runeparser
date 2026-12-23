# RuneParser

**Watch your own boss kills back, tick by tick, and see what to do better next time.**

![Replay of a Vardorvis kill, seen from above, with his swinging axes and the head's shot](docs/replay.gif)

RuneParser records your fight. As soon as the boss is dead you can see where you lost ticks, what hit you, which prayers
were on, and how your DPS compares with what your gear should do. The side panel lists it all. The replay above is on
the optional website, where you can open your own kill right away.

![What to do better: hit by 2 axes, 2 hits got past your prayer, 11 ticks without attacking, no thrall for 23 seconds](docs/what-it-cost.png)

## In the side panel

Works on its own, and sends nothing.

- Time, damage and DPS of your recent kills
- Every attack, hit, gear switch, prayer and supply, in order
- What your setup averages against that boss, so you can tell how you played from how lucky you were

![The side panel: recent kills, and one of them tick by tick](docs/side-panel.png)

## On the website (optional)

- The fight as a replay, and the whole of it on one timeline
- What cost you the most, with a button to that moment
- How you did against players with a similar setup, if you want to know

![Timeline: damage, attacks, lost ticks, damage taken, prayers and supplies](docs/timeline.png)

## Never during a fight

RuneParser only records while you fight. There are no overlays, timers, sounds or prompts, and it doesn't predict
attacks, change menus or send input.

## Privacy

- Uploading is **off by default**, with RuneLite's warning about third-party servers when you turn it on
- An upload holds your own kill: boss, time, gear, inventory, levels, prayers, and the fight tick by tick with what the
  boss sent at you and where you both stood. About other players it only has how many there were
- You're an anonymous id, and not in any ranking, unless you choose to show your name
- Only you can see a new kill for the first hour or longer, unless you publish it sooner. Where you stood is never
  recorded in the Wilderness
- **My data** in the side panel downloads or deletes everything you've uploaded

The website isn't public yet. Until it is, uploading only works with a server on your own computer.

## Development

`./gradlew run` starts RuneLite with the plugin, `./gradlew test` runs the tests. The bosses it knows are in
[BOSSES.md](BOSSES.md), with stats from the [OSRS Wiki](https://oldschool.runescape.wiki)
([CC BY-NC-SA 3.0](https://creativecommons.org/licenses/by-nc-sa/3.0/)). The code is under the
[BSD 2-Clause license](LICENSE).

Created using intellectual property belonging to Jagex Limited under the terms of Jagex's Fan Content Policy. This
content is not endorsed by or affiliated with Jagex.
