# Contributing

`./gradlew run` starts RuneLite with the plugin, and `./gradlew test` runs the tests. To log in with a Jagex account, see
[Using Jagex Accounts](https://github.com/runelite/runelite/wiki/Using-Jagex-Accounts).

- **Bosses:** edit the files in `data/bosses/` and run `python tools/build_boss_table.py`. It writes `monsters.json` and
  `BOSSES.md`; don't edit those by hand.
- **Website:** it isn't public yet, so uploading only works with a server on your own computer.
- **License:** the code is under the [BSD 2-Clause license](LICENSE).
