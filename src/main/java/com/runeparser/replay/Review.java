package com.runeparser.replay;

import com.runeparser.track.Tally;
import com.runeparser.track.TimelineEvent;
import com.runeparser.ui.TimelineText;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import net.runelite.api.gameval.NpcID;
import net.runelite.api.gameval.SpotanimID;

/**
 * The moments of a fight that are worth another look: where you lost time, what hit you and what did less than it could.
 * Lost time is counted the way the website does it, so both say the same.
 */
final class Review
{
	/** More would be a list of everything that happened. */
	private static final int MOST_MOMENTS = 14;
	/** A tick can be lost to nothing more than a late click; from here on it's something to look at. */
	private static final int LONG_GAP = 2;
	/** The part of your hitpoints a hit takes to be worth it. */
	private static final double BIG_HIT = .12;
	private static final int LEAST_BIG_HIT = 10;
	private static final double LOW = .35;
	/** Hits this many ticks apart are one thing that went wrong. */
	private static final int SAME_TROUBLE = 2;
	private static final int LONG_WITHOUT = 8;
	/** With nobody taking anything off the boss for this long, it can't be attacked. */
	private static final int STILL_TICKS = 15;
	private static final int IN_FLIGHT_TICKS = 6;
	private static final int BREATH_TO_SPAWN_TICKS = 10;
	private static final int SPAWN_HITPOINTS = 38;
	private static final double SECONDS_PER_TICK = .6;
	private static final String GROUND = "ground";
	private static final String TOOK = "Took ";
	private static final String PROJECTILE = "projectile";
	private static final Set<String> MELEE = Set.of("Piety", "Chivalry", "Ultimate Strength", "Incredible Reflexes", "Superhuman Strength",
		"Improved Reflexes", "Burst Of Strength", "Clarity Of Thought");
	private static final Set<String> RANGED = Set.of("Rigour", "Deadeye", "Eagle Eye", "Hawk Eye", "Sharp Eye");
	private static final Set<String> MAGIC = Set.of("Augury", "Mystic Vigour", "Mystic Might", "Mystic Lore", "Mystic Will");

	/** From a tick until another. */
	static final class Span
	{
		final int from;
		int to;

		Span(int from, int to)
		{
			this.from = from;
			this.to = to;
		}
	}

	static final class Moment
	{
		final int from;
		/** The last tick of it. */
		final int to;
		final String title;
		final String text;
		/** Something that went well. */
		final boolean good;
		/** About how much damage it cost. */
		private final double cost;

		Moment(int from, int to, String title, String text, boolean good, double cost)
		{
			this.from = from;
			this.to = Math.max(from, to);
			this.title = title;
			this.text = text;
			this.good = good;
			this.cost = cost;
		}
	}

	/** When you could have attacked and didn't. */
	final List<Span> lost = new ArrayList<>();
	/** In the order they happened. */
	final List<Moment> moments = new ArrayList<>();

	private final List<TimelineEvent> events;
	private final Replay replay;
	private final Condition you;
	/** Your attacks, those on adds too. */
	private final List<TimelineEvent> swings;
	private final Map<String, Integer> fastest = new HashMap<>();
	private final double dps;
	/** From here on a hit is a big one. */
	private final int bigHit;
	/** The tick the fight was decided: after the last hit on the boss there's nothing to do better. */
	private final int over;

	/** @param events the timeline, in order */
	Review(List<TimelineEvent> events, Replay replay, boolean solo, double dps)
	{
		this.events = events;
		this.replay = replay;
		this.dps = dps;
		you = replay.condition;
		Condition.Level most = you.levelAt(Condition.HITPOINTS, replay.getStart());
		bigHit = Math.max(LEAST_BIG_HIT, (int) Math.round(BIG_HIT * (most == null ? 99 : most.base)));
		over = all(event -> TimelineEvent.DEATH.equals(event.getType()) || TimelineEvent.HIT.equals(event.getType())).stream()
			.mapToInt(TimelineEvent::getTick).max().orElse(replay.getEnd());
		swings = all(event -> TimelineEvent.ATTACK.equals(event.getType()) || TimelineEvent.ADD_ATTACK.equals(event.getType()));
		for (int i = 1; i < swings.size(); i++)
		{
			int gap = swings.get(i).getTick() - swings.get(i - 1).getTick();
			if (gap >= 2 && Objects.equals(swings.get(i).getItem(), swings.get(i - 1).getItem()))
			{
				fastest.merge(String.valueOf(swings.get(i).getItem()), gap, Math::min);
			}
		}
		findLost(timesAway(solo));
		addHits();
		addLowPoints();
		addAttacks();
		addBestHit();
		addWithout();
		for (TimelineEvent event : all(event -> TimelineEvent.DEATH.equals(event.getType())))
		{
			moments.add(new Moment(event.getTick(), event.getTick(), "You died", prayed(event.getTick()), false, Double.MAX_VALUE));
		}
		moments.sort(Comparator.comparingDouble((Moment moment) -> -moment.cost));
		moments.subList(Math.min(MOST_MOMENTS, moments.size()), moments.size()).clear();
		moments.sort(Comparator.comparingInt((Moment moment) -> moment.from));
	}

	private List<TimelineEvent> all(Predicate<TimelineEvent> wanted)
	{
		return events.stream().filter(wanted).collect(Collectors.toList());
	}

	private List<TimelineEvent> all(String type)
	{
		return all(event -> type.equals(event.getType()));
	}

	/**
	 * What a shot hits with: "magic" or "ranged", or null when that isn't known. Nothing in the game says it, so it's by
	 * their names and the Old School RuneScape Wiki.
	 */
	static String styleOf(Integer projectile)
	{
		switch (projectile == null ? -1 : projectile)
		{
			case SpotanimID.VFX_VARDORVIS_HEAD_PROJECTILE_MAGIC_01:
			case SpotanimID.OLM_WEAK_MAGE_PROJ:
			case SpotanimID.VORKATH_MAGIC_TRAVEL:
			case SpotanimID.LUC2_UNDEAD_DEMON_FIREBALL_PROJ_BIG:
			case SpotanimID.VFX_SMORK_MAGE_ATTACK_PROJANIM01:
			case SpotanimID.MOIA_DAGGER_MAGIC:
			case SpotanimID.VFX_OCELLUS_WATER_ATTACK01_PROJANIM:
			case SpotanimID.VFX_OCELLUS_MAGIC_PROJANIM01:
			case SpotanimID.VFX_OCELLUS_MAGIC_PROJANIM02:
				return "magic";
			case SpotanimID.VFX_VARDORVIS_HEAD_PROJECTILE_RANGED_01:
			case SpotanimID.OLM_WEAK_RANGE_PROJ:
			case SpotanimID.VORKATH_RANGED_TRAVEL:
			case SpotanimID.VFX_SMORK_RANGE_ATTACK_PROJANIM01:
			case SpotanimID.VFX_GUARDIAN_RANGED_PROJANIM01:
			case SpotanimID.MOIA_DAGGER:
			case SpotanimID.VFX_OCELLUS_FIRE_ATTACK01_PROJANIM:
			case SpotanimID.VFX_XARTH_ATTACK_RANGED_PROJECTILE_01:
				return "ranged";
			default:
				return null;
		}
	}

	/** The ticks between two attacks with a weapon; null when that isn't known. */
	private Integer speedOf(TimelineEvent attack)
	{
		return attack.getSpeed() != null ? attack.getSpeed() : fastest.get(String.valueOf(attack.getItem()));
	}

	/** What the whole fight cost you. It's saved with the kill: when it counts something else, {@link Tally} needs a new version. */
	Tally tally()
	{
		int ticks = lost.stream().mapToInt(span -> span.to - span.from).sum();
		int damage = all(TimelineEvent.TAKEN).stream().filter(hit -> hit.getAmount() != null).mapToInt(TimelineEvent::getAmount).sum();
		return new Tally(ticks, damage);
	}

	/** @return the ticks until you can attack again, 0 or less from when you could; null before your first attack */
	Integer readyIn(double tick)
	{
		TimelineEvent last = lastSwing((int) Math.floor(tick));
		Integer speed = last == null ? null : speedOf(last);
		return speed == null ? null : last.getTick() + speed - (int) Math.floor(tick);
	}

	/** @return the attack speed of what you attacked with last */
	Integer speedAt(double tick)
	{
		TimelineEvent last = lastSwing((int) Math.floor(tick));
		return last == null ? null : speedOf(last);
	}

	/** The ticks you had lost since your last attack, up to and with this one; 0 when you weren't losing any. */
	int lostBy(int tick)
	{
		return lost.stream().filter(span -> tick >= span.from && tick < span.to).mapToInt(span -> tick - span.from + 1).sum();
	}

	private TimelineEvent lastSwing(int tick)
	{
		TimelineEvent last = null;
		for (TimelineEvent swing : swings)
		{
			if (swing.getTick() > tick)
			{
				break;
			}
			last = swing;
		}
		return last;
	}

	private void findLost(List<Span> away)
	{
		for (int i = 1; i < swings.size(); i++)
		{
			TimelineEvent before = swings.get(i - 1);
			int to = swings.get(i).getTick();
			Integer speed = speedOf(before);
			int from = speed == null ? to : before.getTick() + speed;
			// Time the boss couldn't be attacked isn't lost: what's left can be a piece before it and one after
			for (Span span : away)
			{
				if (span.to > from && span.from < to)
				{
					lose(from, span.from, before);
					from = span.to;
				}
			}
			lose(from, to, before);
		}
	}

	private void lose(int from, int to, TimelineEvent before)
	{
		if (to <= from)
		{
			return;
		}
		lost.add(new Span(from, to));
		int ticks = to - from;
		if (ticks >= LONG_GAP)
		{
			int damage = (int) Math.round(ticks * SECONDS_PER_TICK * dps);
			moments.add(new Moment(from, to - 1, ticks + " ticks without attacking", "After your attack with " + before.getItem()
				+ (damage > 0 ? ". About " + damage + " damage at your DPS" : ""), false, Math.max(1, damage) * 2));
		}
	}

	/** When the boss couldn't be attacked. */
	private List<Span> timesAway(boolean solo)
	{
		List<Span> spans = new ArrayList<>();
		Integer since = null;
		for (TimelineEvent event : all(TimelineEvent.AWAY))
		{
			boolean on = Boolean.TRUE.equals(event.getOn());
			if (on && since == null)
			{
				since = event.getTick();
			}
			else if (!on && since != null)
			{
				spans.add(new Span(since, event.getTick()));
				since = null;
			}
		}
		if (since != null)
		{
			spans.add(new Span(since, Integer.MAX_VALUE));
		}
		addSpawns(spans);
		if (!addOcellusBreaks(spans) && !solo)
		{
			addStillTimes(spans);
		}
		spans.sort(Comparator.comparingInt((Span span) -> span.from));
		List<Span> merged = new ArrayList<>();
		for (Span span : spans)
		{
			Span last = merged.isEmpty() ? null : merged.get(merged.size() - 1);
			if (last != null && span.from <= last.to)
			{
				last.to = Math.max(last.to, span.to);
			}
			else if (span.to > span.from)
			{
				merged.add(span);
			}
		}
		return merged;
	}

	/** In a team, nobody hurting the boss for long means nobody can. */
	private void addStillTimes(List<Span> spans)
	{
		List<Integer> hits = all(event -> TimelineEvent.HIT.equals(event.getType()) && event.getKind() == null).stream()
			.map(TimelineEvent::getTick).collect(Collectors.toList());
		List<TimelineEvent> readings = all(TimelineEvent.HP);
		for (int i = 1; i < readings.size(); i++)
		{
			int from = readings.get(i - 1).getTick();
			int to = readings.get(i).getTick();
			if (to - from < STILL_TICKS)
			{
				continue;
			}
			// A last hit can still be on its way when it starts, and the first one back needn't move the boss's bar
			int back = hits.stream().filter(tick -> tick > from + IN_FLIGHT_TICKS && tick < to).findFirst().orElse(to);
			if (back >= to - IN_FLIGHT_TICKS)
			{
				spans.add(new Span(from, back));
			}
		}
	}

	/** Nothing hurts Vorkath from his icy breath until his Zombified Spawn is dead. */
	private void addSpawns(List<Span> spans)
	{
		for (Mover spawn : replay.npcs)
		{
			if (!"Zombified Spawn".equals(spawn.name) || spawn.steps.isEmpty())
			{
				continue;
			}
			int start = spawn.steps.get(0).tick;
			int left = SPAWN_HITPOINTS;
			Integer to = spawn.gone;
			for (TimelineEvent hit : all(TimelineEvent.ADD_HIT))
			{
				if (spawn.index.equals(hit.getIndex()) && hit.getTick() >= start && (spawn.gone == null || hit.getTick() <= spawn.gone))
				{
					left -= sum(hit);
					if (left <= 0)
					{
						to = hit.getTick();
						break;
					}
				}
			}
			if (to != null)
			{
				int breath = all(event -> TimelineEvent.MISSILE.equals(event.getType())
					&& Objects.equals(event.getProjectile(), SpotanimID.DRAGON_RANGED_ICE_ATTACK)
					&& event.getTick() <= start && event.getTick() >= start - BREATH_TO_SPAWN_TICKS)
					.stream().mapToInt(TimelineEvent::getTick).min().orElse(start);
				spans.add(new Span(breath, to));
			}
		}
	}

	/**
	 * Between Ocellus' phases there is nothing to attack: from the last damage to his shield until the Blade appears, and
	 * from when it's gone until he lands.
	 *
	 * @return whether it's him
	 */
	private boolean addOcellusBreaks(List<Span> spans)
	{
		Mover blade = replay.npcs.stream().filter(npc -> "The Blade".equals(npc.name) && !npc.steps.isEmpty()).findFirst().orElse(null);
		if (blade == null)
		{
			return false;
		}
		int appears = blade.steps.get(0).tick;
		int shield = all(event -> TimelineEvent.HIT.equals(event.getType()) && Boolean.TRUE.equals(event.getShield())
			&& event.getTick() < appears).stream().mapToInt(TimelineEvent::getTick).max().orElse(Integer.MIN_VALUE);
		Integer before = null;
		for (TimelineEvent reading : all(TimelineEvent.HP))
		{
			// The bar fills up again before the Blade appears: only a drop is damage
			if (reading.getTick() < appears && reading.getPercent() != null)
			{
				shield = before != null && reading.getPercent() < before ? Math.max(shield, reading.getTick()) : shield;
				before = reading.getPercent();
			}
		}
		if (shield > Integer.MIN_VALUE)
		{
			spans.add(new Span(shield, appears));
		}
		replay.npcs.stream().filter(npc -> "Ocellus".equals(npc.name) && blade.gone != null).flatMap(npc -> npc.steps.stream())
			.mapToInt(step -> step.tick).filter(tick -> tick > blade.gone).min().ifPresent(lands -> spans.add(new Span(blade.gone, lands)));
		return true;
	}

	/**
	 * The big hits, those through the wrong prayer and those of an axe. What comes right after each other is one, so small
	 * hits of something you keep standing in count together.
	 */
	private void addHits()
	{
		List<TimelineEvent> together = new ArrayList<>();
		for (TimelineEvent hit : all(event -> TimelineEvent.TAKEN.equals(event.getType()) && "damage".equals(event.getKind())))
		{
			boolean counts = hit.getAmount() != null && hit.getAmount() > 0
				&& (hit.getAmount() >= bigHit || GROUND.equals(hit.getCause()) || isUnprayed(hit) || isAxe(hit));
			if (!counts)
			{
				continue;
			}
			if (!together.isEmpty() && hit.getTick() - together.get(together.size() - 1).getTick() > SAME_TROUBLE)
			{
				addHits(together);
				together.clear();
			}
			together.add(hit);
		}
		if (!together.isEmpty())
		{
			addHits(together);
		}
	}

	private void addHits(List<TimelineEvent> hits)
	{
		TimelineEvent worst = Collections.max(hits, Comparator.comparing(TimelineEvent::getAmount));
		int total = hits.stream().mapToInt(TimelineEvent::getAmount).sum();
		if (total < bigHit && hits.stream().noneMatch(hit -> isUnprayed(hit) || isAxe(hit)))
		{
			return;
		}
		String from = sourceOf(worst);
		moments.add(new Moment(hits.get(0).getTick(), hits.get(hits.size() - 1).getTick(), TOOK + total
			+ (from == null ? "" : " from " + from) + (hits.size() > 1 ? " in " + hits.size() + " hits" : ""), why(worst, hits.size()), false, 2.0 * total));
	}

	/** What really hit you, as far as that can be told; null when it can't. */
	String sourceOf(TimelineEvent hit)
	{
		return isAxe(hit) ? "an axe" : isGround(hit) ? "the ground" : hit.getSource();
	}

	private String why(TimelineEvent hit, int hits)
	{
		if (isAxe(hit))
		{
			return "It was over the tile you were on";
		}
		if (isGround(hit))
		{
			return hits > 1 ? "You stood in it" : "It hit the tile you were on";
		}
		String style = styleOf(hit.getProjectile());
		String prayed = prayed(hit.getTick());
		return style == null ? prayed : (style.equals("magic") ? "A magic attack. " : "A ranged attack. ") + prayed;
	}

	private String prayed(int tick)
	{
		String before = you.protectionAt(tick - 1);
		// Dying puts your prayers out
		boolean died = replay.eventsAt(tick).stream().anyMatch(event -> TimelineEvent.DEATH.equals(event.getType()));
		String prayer = died ? before : you.protectionAt(tick);
		if (Objects.equals(before, prayer))
		{
			return prayer == null ? "No protection prayer on" : "With " + prayer + " on";
		}
		return prayer == null ? before + " had just gone off" : prayer + " only came on that tick";
	}

	/**
	 * Whether it came from the floor. A boss that attacks on the same tick gets the blame in the recording, but a big hit just
	 * as something comes up on the tile you were on is that.
	 */
	private boolean isGround(TimelineEvent hit)
	{
		if (GROUND.equals(hit.getCause()))
		{
			return true;
		}
		Mover.Step mine = replay.you.trueTile(hit.getTick() - 1);
		return mine != null && hit.getAmount() != null && hit.getAmount() >= bigHit && !PROJECTILE.equals(hit.getCause())
			&& replay.isEffectNew(hit.getTick(), new Replay.Tile(mine.x, mine.y));
	}

	private boolean isUnprayed(TimelineEvent hit)
	{
		String style = styleOf(hit.getProjectile());
		String right = style == null ? null : style.equals("magic") ? "Protect From Magic" : "Protect From Missiles";
		return right != null && !you.prayersAt(hit.getTick()).contains(right) && !you.prayersAt(hit.getTick() - 1).contains(right);
	}

	/** Whether it's the hit of an axe: one that is over the tile you're on, or about to be thrown there, hits a tick later. */
	private boolean isAxe(TimelineEvent hit)
	{
		int over = hit.getTick() - 1;
		Mover.Step mine = replay.you.trueTile(over);
		if (mine == null || PROJECTILE.equals(hit.getCause()) || !isBiggest(hit))
		{
			return false;
		}
		for (Mover axe : replay.npcs)
		{
			if (!Objects.equals(axe.id, NpcID.VARDORVIS_AXE) || axe.steps.isEmpty())
			{
				continue;
			}
			Mover.Step at = axe.isHere(over) ? axe.trueTile(over) : axe.steps.get(0).tick == hit.getTick() ? axe.from : null;
			if (at != null && mine.x >= at.x && mine.x < at.x + axe.size && mine.y >= at.y && mine.y < at.y + axe.size)
			{
				return true;
			}
		}
		return false;
	}

	/** Whether nothing hit you harder on the same tick: a boss's own attack can land together with something worse. */
	private boolean isBiggest(TimelineEvent hit)
	{
		return hit.getAmount() != null && replay.eventsAt(hit.getTick()).stream().allMatch(other -> !TimelineEvent.TAKEN.equals(other.getType())
			|| other.getAmount() == null || other.getAmount() <= hit.getAmount());
	}

	/** When you were nearly dead, and when your prayer ran out. */
	private void addLowPoints()
	{
		Map.Entry<Integer, Condition.Level> lowest = null;
		for (Map.Entry<Integer, Condition.Level> entry : you.levelsOf(Condition.HITPOINTS).headMap(over, true).entrySet())
		{
			Condition.Level level = entry.getValue();
			if (level.level > 0 && level.level <= LOW * level.base && (lowest == null || level.level < lowest.getValue().level))
			{
				lowest = entry;
			}
		}
		if (lowest != null)
		{
			int tick = lowest.getKey();
			String down = "Down to " + lowest.getValue().level + " hitpoints";
			// The hit that did it says so itself
			Moment hit = moments.stream().filter(moment -> moment.title.startsWith(TOOK) && tick >= moment.from && tick <= moment.to)
				.findFirst().orElse(null);
			moments.remove(hit);
			moments.add(hit == null ? new Moment(tick, tick, down, "The closest you came to dying", false, 100)
				: new Moment(hit.from, hit.to, hit.title, hit.text + ". " + down + ", your lowest", false, hit.cost + 100));
		}
		for (Map.Entry<Integer, Condition.Level> entry : you.levelsOf(Condition.PRAYER).headMap(over, true).entrySet())
		{
			if (entry.getValue().level == 0 && entry.getKey() > 0)
			{
				moments.add(new Moment(entry.getKey(), entry.getKey(), "Out of prayer points", "Your prayers went off", false, 90));
				break;
			}
		}
	}

	/** Attacks that couldn't do anything, those in a stance that does less, and those without a prayer. */
	private void addAttacks()
	{
		Set<String> misread = misreadWeapons();
		List<TimelineEvent> attacks = all(event -> TimelineEvent.ATTACK.equals(event.getType()) && !misread.contains(event.getItem()));
		addRuns(attacks, attack -> attack.getImmune() != null, " did nothing", attack -> attack.getItem() + ": " + attack.getImmune(), 1, 40);
		addRuns(attacks, this::isBare, " without a boosting prayer", TimelineEvent::getItem, 2, 5);
		Map<String, List<TimelineEvent>> weaker = new HashMap<>();
		attacks.stream().filter(attack -> attack.getBetter() != null)
			.forEach(attack -> weaker.computeIfAbsent(attack.getItem() + "/" + attack.getBetter(), key -> new ArrayList<>()).add(attack));
		for (List<TimelineEvent> same : weaker.values())
		{
			TimelineEvent first = same.get(0);
			moments.add(new Moment(first.getTick(), first.getTick(), many(same.size(), "attack") + " in a weaker stance", first.getItem() + ": "
				+ first.getBetter() + " averages " + first.getGain() + "% more", false, .3 * same.size() * (first.getGain() == null ? 1 : first.getGain())));
		}
	}

	/** Attacks in a row with the same thing wrong are one moment, from this many on. */
	private void addRuns(List<TimelineEvent> attacks, Predicate<TimelineEvent> wrong, String title, Function<TimelineEvent, String> text,
		int least, double cost)
	{
		List<TimelineEvent> run = new ArrayList<>();
		for (int i = 0; i <= attacks.size(); i++)
		{
			if (i < attacks.size() && wrong.test(attacks.get(i)))
			{
				run.add(attacks.get(i));
			}
			else
			{
				if (run.size() >= least)
				{
					moments.add(new Moment(run.get(0).getTick(), run.get(run.size() - 1).getTick(), many(run.size(), "attack") + title,
						text.apply(run.get(0)), false, cost * run.size()));
				}
				run.clear();
			}
		}
	}

	private boolean isBare(TimelineEvent attack)
	{
		Set<String> right = prayersFor(attack.getStyle());
		return right != null && !you.isBefore(attack.getTick()) && Collections.disjoint(you.prayersAt(attack.getTick()), right);
	}

	/** Weapons that hit harder than they can: then their style was read wrong, and so is what follows from it. */
	private Set<String> misreadWeapons()
	{
		Set<String> misread = new HashSet<>();
		for (TimelineEvent hit : all(event -> TimelineEvent.HIT.equals(event.getType()) && event.getMaxHit() != null && event.getHits() != null))
		{
			TimelineEvent from = replay.attackOf(hit);
			if (from != null && from.getItem() != null && hit.getHits().stream().anyMatch(amount -> amount > hit.getMaxHit()))
			{
				misread.add(from.getItem());
			}
		}
		return misread;
	}

	private static Set<String> prayersFor(String style)
	{
		String start = style == null ? "" : style;
		return start.startsWith("ranged") ? RANGED : start.startsWith("magic") ? MAGIC
			: start.startsWith("stab") || start.startsWith("slash") || start.startsWith("crush") ? MELEE : null;
	}

	private void addBestHit()
	{
		TimelineEvent best = all(event -> TimelineEvent.HIT.equals(event.getType()) && Boolean.TRUE.equals(event.getMatched())).stream()
			.max(Comparator.comparingInt(Review::sum)).orElse(null);
		if (best == null || sum(best) == 0)
		{
			return;
		}
		TimelineEvent from = replay.attackOf(best);
		String hits = best.getHits().size() < 2 ? "" : ": " + best.getHits().stream().map(String::valueOf).collect(Collectors.joining(", "));
		String with = from == null ? "Your best hit" : (Boolean.TRUE.equals(from.getSpecial()) ? "A special with " : "With ") + from.getItem();
		// It's always in the list
		moments.add(new Moment(best.getTick(), best.getTick(), sum(best) + " damage in one go", with + hits, true, Double.MAX_VALUE));
	}

	/** Times without a thrall or a boost, in a fight you had one in. */
	private void addWithout()
	{
		if (you.thralls().containsValue(true))
		{
			addSpans(you.thralls(), "No thrall", "A thrall hits every 4 ticks", "You only summoned one at ", 2.5 / 4);
		}
		Map<String, Long> styles = all(TimelineEvent.ATTACK).stream().map(attack -> prayersFor(attack.getStyle())).filter(Objects::nonNull)
			.map(right -> right == MELEE ? "Strength" : right == RANGED ? "Ranged" : "Magic")
			.collect(Collectors.groupingBy(skill -> skill, Collectors.counting()));
		if (styles.isEmpty())
		{
			return;
		}
		String skill = Collections.max(styles.entrySet(), Map.Entry.comparingByValue()).getKey();
		TreeMap<Integer, Boolean> boosted = new TreeMap<>();
		you.levelsOf(skill).forEach((tick, level) -> boosted.put(tick, level.level > level.base));
		if (boosted.containsValue(true))
		{
			addSpans(boosted, "No " + skill + " boost", "Your " + skill + " was back to normal", "You only boosted at ", 1);
		}
	}

	/** @param late what to say when it's before the first one, with the time of that after it */
	private void addSpans(TreeMap<Integer, Boolean> on, String title, String text, String late, double costPerTick)
	{
		Integer since = null;
		boolean had = false;
		TreeMap<Integer, Boolean> all = new TreeMap<>(on.headMap(over, true));
		all.put(over, true);
		for (Map.Entry<Integer, Boolean> entry : all.entrySet())
		{
			if (!entry.getValue())
			{
				since = since == null ? entry.getKey() : since;
				continue;
			}
			if (since != null && entry.getKey() - since >= LONG_WITHOUT)
			{
				int ticks = entry.getKey() - since;
				boolean first = !had && entry.getKey() < over;
				moments.add(new Moment(since, entry.getKey() - 1, title + (first ? " for the first " : " for ") + TimelineText.time(ticks),
					first ? late + TimelineText.time(entry.getKey()) : text, false, ticks * costPerTick));
			}
			had = true;
			since = null;
		}
	}

	private static String many(int count, String what)
	{
		return count + " " + what + (count == 1 ? "" : "s");
	}

	private static int sum(TimelineEvent hit)
	{
		return hit.getHits() == null ? 0 : hit.getHits().stream().mapToInt(Integer::intValue).sum();
	}
}
