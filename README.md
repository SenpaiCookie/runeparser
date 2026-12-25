# RuneParser

**Shows you what to do better after a boss kill.**

![What to do better: hit by 2 axes, 2 hits got past your prayer, 11 ticks without attacking, no thrall for 23 seconds](docs/what-it-cost.png)

Once the boss is dead, RuneParser goes through the fight and points out what cost you the most:

- Hits you took in a bad spot, or without the right prayer on
- Ticks you didn't attack, and about how much damage they were worth
- Time without a thrall or a boost
- Attacks without a boosting prayer, or in a weaker stance

Click one to watch that moment again. In RuneLite you can do that in 3D, with the game's own models and the room you were in:

![The replay of a Vardorvis kill in 3D: attacking him while his axes swing across the room](docs/replay-3d.png)

You can also watch it from above, in RuneLite or on the optional website, where the picture at the top is from.

## In the side panel

Works on its own, and sends nothing.

- Time, damage and DPS of your recent kills
- Whether you're getting better: time, ticks lost and damage taken next to your last 10 kills of the same boss
- Every attack, hit, gear switch, prayer and supply, in order
- **Watch replay**: the fight in its own window, in 3D or from above. Next to it: what you wore, carried and prayed,
  everybody's true tile, and the moments that cost you the most
- Fights you died in too, with what hit you last
- What your setup averages against that boss, so you can tell how you played from how lucky you were

![The side panel: recent kills, and one of them tick by tick](docs/side-panel.png)

## On the website (optional)

- The fight as a replay, and the whole of it on one timeline
- What cost you the most, with a button to that moment
- How you did against players with a similar setup, if you want to know

![Replay of a Vardorvis kill, seen from above, with his swinging axes and the head's shot](docs/replay.gif)

![Timeline: damage, attacks, lost ticks, damage taken, prayers and supplies](docs/timeline.png)

## Never during a fight

RuneParser only records while you fight, and the replay window is blank then. There are no overlays, timers, sounds or
prompts.

## Privacy

- Uploading is **off by default**, with RuneLite's warning about third-party servers when you turn it on
- An upload holds your own kill: boss, time, gear, inventory, levels, prayers, and the fight tick by tick with what the
  boss sent at you, the shape of the room and where you both stood. About other players it only has how many there were
- Fights you died in stay on your computer, unless you choose to send them. What you and the room looked like, for the 3D replay,
  always does
- You're an anonymous id, and not in any ranking, unless you choose to show your name. With your name, your XP in the
  combat skills is sent too, to check it against the hiscores
- The website is told when a boss fight starts, as only kills sent right after the fight can be ranked. It stores nothing
  about that
- Only you can see a new kill for the first hour or longer, unless you publish it sooner. Where you stood is never
  recorded in the Wilderness
- **My data** in the side panel downloads or deletes everything you've uploaded

## Credits

Boss stats are from the [OSRS Wiki](https://oldschool.runescape.wiki)
([CC BY-NC-SA 3.0](https://creativecommons.org/licenses/by-nc-sa/3.0/)). [BOSSES.md](BOSSES.md) lists the bosses RuneParser
knows.

Created using intellectual property belonging to Jagex Limited under the terms of Jagex's Fan Content Policy. This
content is not endorsed by or affiliated with Jagex.
