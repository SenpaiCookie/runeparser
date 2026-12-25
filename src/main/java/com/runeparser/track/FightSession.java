package com.runeparser.track;

import com.runeparser.calc.Loadout;
import com.runeparser.calc.LuckCalculator;
import com.runeparser.calc.LuckResult;
import com.runeparser.calc.MonsterStats;
import com.runeparser.calc.ObservedAttack;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import net.runelite.api.NPC;

/**
 * One boss fight, from the first hitsplat anyone lands on it until it dies.
 */
final class FightSession
{
	static final double SECONDS_PER_TICK = 0.6;

	final String boss;
	final int startTick;
	final long startMillis;
	/** For the website, when it's a boss it knows; else null. */
	LiveFight live;
	int lastActivityTick;
	int lastMyHitTick;
	/** Whether you've hit the boss yourself; other players' hits can start the fight. */
	boolean joined;
	/** The boss NPC last hit, until it leaves the scene; while it's there, hitting its adds is part of this fight. */
	NPC bossNpc;
	/** The index of the boss NPC last hit, also when it's gone. */
	int bossIndex;
	/** There's nothing of the boss to attack right now. */
	boolean away;
	/** The boss has an "Attack" option while it can be attacked, so not having it says something. */
	boolean attackOption;

	/** The hitpoints the boss's bar on top of the screen says it starts with; 0 when the bar wasn't seen. */
	int bossHitpoints;

	int myDamage;
	int othersDamage;
	/**
	 * Poison, venom, burn and bleed on the boss. The game doesn't say who applied them, so they only
	 * count as yours in a solo kill.
	 */
	int damageOverTime;
	/** NPC index -> what's known of its hitpoints. */
	private final Map<Integer, Health> health = new HashMap<>();
	/** NPC index -> the phase it said it starts, where its NPC id stays the same. */
	final Map<Integer, MonsterStats> shouted = new HashMap<>();
	/** Until this tick the boss is stunned, and without its armour (Bork). */
	int stunnedUntil = Integer.MIN_VALUE;
	/** Until this tick the boss takes less damage than your setup does, or none (Vorkath's specials). */
	int shieldedUntil = Integer.MIN_VALUE;
	/** Ids of other players seen attacking the boss; only counted, never stored or sent. */
	final Set<Integer> otherPlayers = new HashSet<>();
	/** Hitsplat type -> {count, total}, for the debug log. */
	final Map<Integer, int[]> hitsplatTypes = new TreeMap<>();
	/** Category of the boss in the stats table, e.g. "Theatre of Blood"; null if not in it. */
	String category;
	/** Mode -> hitsplats on forms with that mode (ToB Hard mode NPCs have their own ids). */
	private final Map<String, Integer> modeVotes = new HashMap<>();

	Health healthOf(int npcIndex)
	{
		return health.computeIfAbsent(npcIndex, i -> new Health());
	}

	/** The part of its hitpoints an NPC with this name has left, 1 when nobody has hit it yet. */
	double fractionOf(String npcName)
	{
		return health.values().stream().filter(h -> npcName.equalsIgnoreCase(h.name)).mapToDouble(h -> h.fraction).min().orElse(1);
	}

	/** At the end of the fight: a bar that was still empty then was the boss's own. */
	void noteEmptyBars()
	{
		health.forEach((npcIndex, h) ->
		{
			if (h.emptyTick != null)
			{
				noteEmpty(npcIndex, h);
			}
		});
	}

	void noteEmpty(int npcIndex, Health h)
	{
		TimelineEvent empty = TimelineEvent.hp(h.emptyTick, 0);
		empty.setIndex(npcIndex);
		addEvent(empty);
		h.percent = 0;
	}

	/** What's known of an NPC's hitpoints during the fight. */
	static final class Health
	{
		String name;
		/** Between 0 and 1. */
		double fraction = 1;
		/** The last percentage in the timeline. */
		int percent = -1;
		/** Of how many hitpoints that is, as last put in the timeline; 0 while the game hasn't shown it. */
		int hitpoints;
		/** The last tick its bar was empty, while it isn't sure that this was its hitpoints. */
		Integer emptyTick;
		/** The part left of the form that decides its defence, now and when it last changed form. */
		double deciding = 1;
		double settled = 1;
	}

	void noteForm(String formCategory, String formMode)
	{
		if (category == null)
		{
			category = formCategory;
		}
		if (formMode != null)
		{
			modeVotes.merge(formMode, 1, Integer::sum);
		}
	}

	/** The mode most hitsplats landed on, or null. */
	String mode()
	{
		String best = null;
		int bestVotes = 0;
		for (Map.Entry<String, Integer> vote : modeVotes.entrySet())
		{
			if (vote.getValue() > bestVotes)
			{
				best = vote.getKey();
				bestVotes = vote.getValue();
			}
		}
		return best;
	}

	/** Set once the boss died, or you did; we wait a few ticks for the kill count and duration messages. */
	Integer endTick;
	/** You died alone, so the boss won. */
	boolean died;
	/** Tick to record the kill on, once the messages after the kill have had time to arrive. */
	int finishTick;
	Integer killCount;
	Double officialSeconds;

	/** Enough for a long fight without letting a stuck session grow forever. */
	private static final int MAX_TIMELINE_EVENTS = 10000;
	/** The same for what everyone looked like. */
	private static final int MAX_LOOKS = 20000;

	/** Your attacks as they landed; {@link AttackScorer} works out the rest at the end. */
	private final List<TrackedAttack> tracked = new ArrayList<>();
	private final List<ObservedAttack> attacks = new ArrayList<>();
	/** Absolute game ticks until {@link #toRecord()} makes them relative. */
	private final List<TimelineEvent> timeline = new ArrayList<>();
	private final List<LookEvent> looks = new ArrayList<>();
	/** Normal attacks the calculator could model; setup DPS comes from these. */
	private final Map<String, Integer> weaponUse = new HashMap<>();
	private final Map<String, Loadout> loadoutByWeapon = new HashMap<>();
	/** Every attack, specials included, for showing the weapon when no normal attack was modelled. */
	private final Map<String, Integer> anyWeaponUse = new HashMap<>();
	private final Map<String, Loadout> anyLoadoutByWeapon = new HashMap<>();
	private double setupExpectedDamage;
	private int setupAttackTicks;
	private int setupAttacks;
	/**
	 * The same, from the normal attack of weapons only used for specials: the setup DPS of a kill made
	 * of specials alone (a one-hit Brutus), so it can still be compared against the gear it was done in.
	 */
	private double specialSetupExpectedDamage;
	private int specialSetupAttackTicks;
	private int specialSetupAttacks;
	private int normalAttacks;
	private int specialAttacks;

	FightSession(String boss, int startTick, long startMillis)
	{
		this.boss = boss;
		this.startTick = startTick;
		this.startMillis = startMillis;
		this.lastActivityTick = startTick;
		this.lastMyHitTick = startTick;
	}

	boolean isEnding()
	{
		return endTick != null;
	}

	void add(TrackedAttack attack)
	{
		tracked.add(attack);
	}

	/** Scores every attack; before {@link #toRecord()}, once it's known which mode the kill was in. */
	void score(AttackScorer scorer, String mode)
	{
		List<TimelineEvent> drains = new ArrayList<>();
		for (AttackScorer.Scored scored : scorer.score(tracked, mode, drains))
		{
			count(scored.observed, scored.attack.getLoadout());
			// An attack the boss was immune to says nothing about what the setup does
			if (scored.attack.getAttack().getImmune() == null)
			{
				if (scored.observed.isSpecial())
				{
					specialAttacks++;
				}
				else
				{
					normalAttacks++;
				}
			}
		}
		drains.forEach(this::addEvent);
	}

	private void count(ObservedAttack attack, Loadout loadout)
	{
		attacks.add(attack);
		anyWeaponUse.merge(loadout.getWeaponName(), 1, Integer::sum);
		anyLoadoutByWeapon.putIfAbsent(loadout.getWeaponName(), loadout);
		if (attack.getModel().isSupported() && !attack.isSpecial())
		{
			String weapon = loadout.getWeaponName();
			weaponUse.merge(weapon, 1, Integer::sum);
			loadoutByWeapon.putIfAbsent(weapon, loadout);
			setupExpectedDamage += attack.getModel().expectedDamage();
			setupAttackTicks += loadout.getAttackSpeed();
			setupAttacks++;
		}
		else if (attack.getModel().isSupported())
		{
			// The model is the weapon's normal attack; specials themselves aren't modelled
			specialSetupExpectedDamage += attack.getModel().expectedDamage();
			specialSetupAttackTicks += loadout.getAttackSpeed();
			specialSetupAttacks++;
		}
	}

	void addEvent(TimelineEvent event)
	{
		if (timeline.size() < MAX_TIMELINE_EVENTS)
		{
			timeline.add(event);
		}
	}

	void addLooks(List<LookEvent> events)
	{
		if (looks.size() < MAX_LOOKS)
		{
			looks.addAll(events);
		}
	}

	List<TrackedAttack> trackedAttacks()
	{
		return tracked;
	}

	int attackCount()
	{
		return tracked.size();
	}

	/**
	 * What the boss's hitpoints must be about, going by the damage: all of it when the boss died, else what its bar
	 * says that the damage was a part of.
	 */
	int hitpointsByDamage()
	{
		int damage = myDamage + othersDamage;
		Integer left = died ? bossLeft() : null;
		return left == null || left >= 100 ? damage : damage * 100 / (100 - left);
	}

	private List<LookEvent> relativeLooks()
	{
		List<LookEvent> events = new ArrayList<>(looks);
		if (died)
		{
			events.removeIf(event -> event.getTick() > endTick);
		}
		for (LookEvent event : events)
		{
			event.setTick(event.getTick() - startTick);
		}
		return events;
	}

	/** The percentage of its hitpoints the boss had left after the last hit, or null when its bar wasn't seen. */
	private Integer bossLeft()
	{
		Health boss = health.get(bossIndex);
		return boss == null || boss.percent < 0 ? null : boss.percent;
	}

	KillRecord toRecord()
	{
		KillRecord record = new KillRecord();
		record.setId(UUID.randomUUID().toString());
		record.setBoss(boss);

		// Attacks are logged when their hitsplat lands, so sort them back to the tick they started
		List<TimelineEvent> events = new ArrayList<>(timeline);
		if (died)
		{
			// Coming back to life changes your gear, prayers and hitpoints
			events.removeIf(event -> event.getTick() > endTick);
			record.setDied(true);
			record.setBossLeft(bossLeft());
		}
		for (TimelineEvent event : events)
		{
			event.setTick(event.getTick() - startTick);
		}
		events.sort(Comparator.comparingInt(TimelineEvent::getTick));
		record.setTimeline(events);
		record.setTimelineEvents(events.size());
		record.setLooks(relativeLooks());
		record.setTimestamp(startMillis);
		if (live != null)
		{
			record.setLive(live);
			record.setExperience(live.experienceByName());
		}
		record.setKillCount(killCount);

		int end = endTick != null ? endTick : lastActivityTick;
		double tickSeconds = Math.max(1, end - startTick) * SECONDS_PER_TICK;
		record.setOfficialDuration(officialSeconds != null);
		record.setDurationSeconds(officialSeconds != null ? officialSeconds : tickSeconds);
		record.setTeamSize(1 + otherPlayers.size());
		record.setSolo(otherPlayers.isEmpty() && othersDamage == 0);
		int damage = record.isSolo() ? myDamage + damageOverTime : myDamage;
		record.setDamage(damage);
		record.setOthersDamage(othersDamage);
		record.setDps(damage / record.getDurationSeconds());
		// A few attacks say nothing about the rest of a fight: Bork's armour isn't known, and one swing at the
		// Smorks isn't what a fight with three weapons averages
		boolean setupKnown = setupAttackTicks > 0 && 2 * setupAttacks >= normalAttacks;
		if (setupKnown)
		{
			record.setSetupDps(setupExpectedDamage / (setupAttackTicks * SECONDS_PER_TICK));
		}
		else if (specialSetupAttackTicks > 0 && 2 * specialSetupAttacks >= normalAttacks + specialAttacks)
		{
			record.setSetupDps(specialSetupExpectedDamage / (specialSetupAttackTicks * SECONDS_PER_TICK));
		}

		// The killing blow is capped by the boss's remaining hitpoints, so it's left out of the luck
		List<ObservedAttack> counted = attacks.isEmpty() || died ? attacks : attacks.subList(0, attacks.size() - 1);
		LuckResult luck = LuckCalculator.summarize(counted);
		record.setAttacksCounted(luck.getAttacksCounted());
		record.setSpecialAttacks(luck.getSpecialAttacks());
		record.setUnsupportedAttacks(luck.getUnsupportedAttacks());
		record.setAmbiguousAttacks(luck.getAmbiguousAttacks());
		record.setUnsupportedReasons(luck.getUnsupportedReasons());
		record.setLuckDamage(luck.getDamage());
		record.setLuckExpectedDamage(luck.getExpectedDamage());
		record.setLuckPercentile(luck.getDamagePercentile());
		record.setHits(luck.getHits());
		record.setRolls(luck.getRolls());
		record.setExpectedHits(luck.getExpectedHits());
		record.setAccuracyPercentile(luck.getAccuracyPercentile());
		record.setDamageRollPercentile(luck.getDamageRollPercentile());
		record.setMaxHitObserved(luck.getMaxHitObserved());
		record.setMaxHitModel(luck.getMaxHitModel());
		record.setModelMismatch(luck.isModelMismatch());

		Loadout main = setupKnown ? mostUsed(weaponUse, loadoutByWeapon) : null;
		if (main == null)
		{
			// Only specials or attacks we can't model (or no attack matched): show what was used anyway
			main = mostUsed(anyWeaponUse, anyLoadoutByWeapon);
		}
		if (main == null)
		{
			applyStartingGear(record, events);
		}
		else
		{
			record.setWeapon(main.getWeaponName());
			record.setStyle(main.getStyle() == null ? null : main.getStyle().describe());
			record.setAttackLevel(main.getAttackLevel());
			record.setStrengthLevel(main.getStrengthLevel());
			record.setRangedLevel(main.getRangedLevel());
			record.setMagicLevel(main.getMagicLevel());
			record.setPrayers(main.getPrayers());
			record.setGear(main.getGearNames());
		}
		return record;
	}

	private static Loadout mostUsed(Map<String, Integer> use, Map<String, Loadout> loadouts)
	{
		String best = null;
		int bestCount = 0;
		for (Map.Entry<String, Integer> entry : use.entrySet())
		{
			if (entry.getValue() > bestCount)
			{
				best = entry.getKey();
				bestCount = entry.getValue();
			}
		}
		return best == null ? null : loadouts.get(best);
	}

	/** Gear and prayers from the start of the fight, when no attack of ours could be matched. */
	private static void applyStartingGear(KillRecord record, List<TimelineEvent> events)
	{
		for (TimelineEvent event : events)
		{
			if (TimelineEvent.GEAR.equals(event.getType()) && event.getItems() != null)
			{
				record.setWeapon(event.getItems().get("Weapon"));
				record.setGear(new ArrayList<>(event.getItems().values()));
				record.setPrayers(event.getPrayers());
				return;
			}
		}
	}
}
