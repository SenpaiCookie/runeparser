package com.runeparser.track;

import com.runeparser.calc.CombatType;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import net.runelite.api.Skill;

/**
 * Tells your own hitsplats from ones that land on the same tick but aren't yours (a thrall, recoil),
 * using combat XP: your attacks always give XP in proportion to the damage they deal, while thrall
 * hits and recoil give none.
 *
 * XP per point of damage is fixed for a fight: 4 in your combat skills plus 4/3 Hitpoints for melee
 * and ranged (16/3 in all), times the boss's combat XP bonus. Magic also gives XP per cast, so only
 * its Hitpoints XP (4/3 per damage) is used. The rate is learned during the fight, as the median over
 * the attacks so far, and only trusted after a few: the boss table's bonus can be wrong (versions of a
 * boss share NPC ids, like post-quest and Awakened Vardorvis). When the learned rate agrees with the
 * table's, the table's exact value is used. Attacks from before the rate was trusted are checked as
 * soon as it is ({@link #catchUp}), and a fight too short to learn it falls back to the table
 * ({@link #flush}).
 *
 * When an attack's hitsplats add up to more than its XP explains, the hitsplats that make up the
 * difference are split off.
 *
 * Client thread only.
 */
final class XpSplit
{
	private static final Skill[] MELEE = {Skill.ATTACK, Skill.STRENGTH, Skill.DEFENCE, Skill.HITPOINTS};
	private static final Skill[] RANGED = {Skill.RANGED, Skill.DEFENCE, Skill.HITPOINTS};
	/** Spells also give a fixed amount of Magic XP per cast, so only Hitpoints XP follows the damage. */
	private static final Skill[] MAGIC = {Skill.HITPOINTS};
	private static final Skill[] ALL = {Skill.ATTACK, Skill.STRENGTH, Skill.DEFENCE, Skill.RANGED, Skill.MAGIC, Skill.HITPOINTS};

	/** XP per damage with no bonus: melee and ranged give 4 in the trained skills and 4/3 Hitpoints. */
	static final double BASE_XP_PER_DAMAGE = 16 / 3.0;
	/** Magic: only Hitpoints XP follows the damage. */
	static final double BASE_MAGIC_XP_PER_DAMAGE = 4 / 3.0;
	/** A learned rate this far from the table's is trusted over the table. */
	private static final double MISMATCH = 0.03;

	/** Attacks needed before the XP per damage is trusted. */
	private static final int MIN_SAMPLES = 3;
	private static final int MAX_SAMPLES = 60;
	/** XP gives damage to within a fraction of a point; this much difference is noise. */
	static final double TOLERANCE = 0.75;
	/** The game shows XP without its decimals, so a drop can be off by almost this much in each skill. */
	private static final double XP_ROUNDING = 1;
	/** Thrall hits and most recoil are at most this; anything bigger is taken for the attack's own. */
	static final int SMALL_HIT = 4;
	private static final int KEEP_TICKS = 12;

	private final Map<Skill, Integer> lastXp = new EnumMap<>(Skill.class);
	/** Tick -> XP gained per skill on that tick, until an attack claims it. */
	private final TreeMap<Integer, Map<Skill, Integer>> gains = new TreeMap<>();
	/** Attack style -> XP per damage of attacks so far this fight. */
	private final Map<CombatType, List<Double>> ratios = new HashMap<>();
	/** Attacks seen before their style's XP per damage was known, to check once it is. */
	private final List<Waiting> waiting = new ArrayList<>();
	/** The boss's combat XP bonus in percent, when the boss table has it. */
	private Double bonus;
	/** An attack in this fight gave XP, so one that gives none did no damage (at 200M XP none ever do). */
	private boolean givesXp;

	void reset()
	{
		lastXp.clear();
		gains.clear();
		ratios.clear();
		waiting.clear();
	}

	/** XP per damage depends on the boss, so start learning it again. */
	void newFight()
	{
		ratios.clear();
		waiting.clear();
		bonus = null;
		givesXp = false;
	}

	/** The boss's combat XP bonus in percent from the boss table, or null when it isn't known. */
	void setBonus(Double bonus)
	{
		this.bonus = bonus;
	}

	/** XP per damage for an attack style: from the boss's bonus, or learned; null while neither is known. */
	private Double xpPerDamage(CombatType type)
	{
		List<Double> samples = ratios.get(type);
		Double learned = samples != null && samples.size() >= MIN_SAMPLES ? median(samples) : null;
		if (learned == null || bonus == null)
		{
			// Not trusted before the fight's own XP confirms it, table bonus or not
			return learned;
		}
		double known = tableXpPerDamage(type);
		return Math.abs(learned - known) / known > MISMATCH ? learned : known;
	}

	private double tableXpPerDamage(CombatType type)
	{
		return (type == CombatType.MAGIC ? BASE_MAGIC_XP_PER_DAMAGE : BASE_XP_PER_DAMAGE) * (1 + bonus / 100);
	}

	/**
	 * The best rate there is for a style: trusted, else the table's, else the median of what little was
	 * seen; null when there's nothing to go on.
	 */
	Double bestXpPerDamage(CombatType type)
	{
		Double trusted = xpPerDamage(type);
		if (trusted != null)
		{
			return trusted;
		}
		if (bonus != null)
		{
			return tableXpPerDamage(type);
		}
		List<Double> samples = ratios.get(type);
		return samples == null || samples.isEmpty() ? null : median(samples);
	}

	void onXp(int tick, Skill skill, int xp)
	{
		Integer before = lastXp.put(skill, xp);
		if (before != null && xp > before && isCombat(skill))
		{
			gains.computeIfAbsent(tick, t -> new EnumMap<>(Skill.class)).merge(skill, xp - before, Integer::sum);
		}
	}

	void prune(int tick)
	{
		gains.headMap(tick - KEEP_TICKS).clear();
	}

	/**
	 * Whether a tick's hitsplats can be an attack's, going by its XP. A thrall hit or recoil often lands
	 * between a slow attack (ranged, magic) and its own hitsplat, and would take its place.
	 *
	 * Only small hitsplats are in doubt, and only when the attack's XP stands for clearly other damage.
	 */
	boolean canBeFrom(int attackTick, CombatType type, List<Integer> hitsplats)
	{
		int sum = 0;
		for (int hit : hitsplats)
		{
			sum += hit;
		}
		int xp = gained(attackTick, type, false);
		if (sum > SMALL_HIT || (xp == 0 && !givesXp))
		{
			return true;
		}
		Double rate = bestXpPerDamage(type);
		double damage = xp / (rate != null ? rate : type == CombatType.MAGIC ? BASE_MAGIC_XP_PER_DAMAGE : BASE_XP_PER_DAMAGE);
		if (Math.abs(damage - sum) <= 1 + TOLERANCE)
		{
			return true;
		}
		// The attack's own hitsplats together with somebody else's
		return hitsplats.size() > 1 && bestRemoval(hitsplats, sum - damage) != null;
	}

	/** Whether an attack's XP stands for just these hitsplats, or for these with somebody else's among them. */
	boolean explains(int attackTick, CombatType type, List<Integer> hitsplats)
	{
		int xp = gained(attackTick, type, false);
		Double rate = bestXpPerDamage(type);
		if (xp == 0 || rate == null)
		{
			return false;
		}
		int sum = 0;
		for (int hit : hitsplats)
		{
			sum += hit;
		}
		return Math.abs(xp / rate - sum) <= TOLERANCE || (hitsplats.size() > 1 && bestRemoval(hitsplats, sum - xp / rate) != null);
	}

	/** Whether you gained this style's XP on a tick, as you do on the tick of an attack that will do damage. */
	boolean gainedOn(int tick, CombatType type)
	{
		Map<Skill, Integer> gained = gains.get(tick);
		return gained != null && Arrays.stream(skillsFor(type)).anyMatch(skill -> skill != Skill.HITPOINTS && gained.containsKey(skill));
	}

	/**
	 * Whether hitsplats can be from an attack that gave no XP. It did no damage then, so one of them is its 0. Big
	 * ones get the benefit of the doubt: only a thrall's or recoil's are this small.
	 */
	boolean canBeWithoutXp(List<Integer> hitsplats)
	{
		int sum = 0;
		for (int hit : hitsplats)
		{
			sum += hit;
		}
		return !givesXp || sum > SMALL_HIT || hitsplats.contains(0);
	}

	/** Whether attacks in this fight give XP at all. */
	boolean givesXp()
	{
		return givesXp;
	}

	/**
	 * Whether an attack that was aimed at an add, but can hit several monsters, also reached the boss. Small
	 * hitsplats there can be a thrall's instead: its XP then stands for the damage on the adds alone.
	 *
	 * @param hitsplats what landed on the boss
	 * @param onAdds your damage on adds at the time. Adds give no bonus XP
	 */
	boolean reachedBoss(int attackTick, CombatType type, List<Integer> hitsplats, int onAdds, boolean thrall)
	{
		int sum = 0;
		for (int hit : hitsplats)
		{
			sum += hit;
		}
		if (sum > SMALL_HIT || !thrall)
		{
			return true;
		}
		int xp = gained(attackTick, type, false);
		if (sum == 0 || (xp == 0 && !givesXp))
		{
			// Nothing to tell by. A thrall often hits 0, and few arrows aimed at an add get to the boss
			return false;
		}
		double base = type == CombatType.MAGIC ? BASE_MAGIC_XP_PER_DAMAGE : BASE_XP_PER_DAMAGE;
		Double rate = bestXpPerDamage(type);
		double unexplained = xp - onAdds * base - sum * (rate != null ? rate : base);
		return Math.abs(unexplained) < XP_ROUNDING * (type == CombatType.MAGIC ? 1 : 2);
	}

	/**
	 * The XP an attack gave: what the attack's skills gained from the tick before it to the tick after
	 * (the XP drop comes with the attack, before its hitsplat). Claimed, so no other attack counts it.
	 */
	int claim(int attackTick, CombatType type)
	{
		int xp = gained(attackTick, type, true);
		givesXp |= xp > 0;
		return xp;
	}

	private int gained(int attackTick, CombatType type, boolean take)
	{
		Skill[] skills = skillsFor(type);
		int xp = 0;
		Iterator<Map<Skill, Integer>> it = gains.subMap(attackTick - 1, true, attackTick + 1, true).values().iterator();
		while (it.hasNext())
		{
			Map<Skill, Integer> tickGains = it.next();
			for (Skill skill : skills)
			{
				Integer gained = take ? tickGains.remove(skill) : tickGains.get(skill);
				if (gained != null)
				{
					xp += gained;
				}
			}
			if (take && tickGains.isEmpty())
			{
				it.remove();
			}
		}
		return xp;
	}

	/**
	 * Takes the hitsplats an attack's XP doesn't explain out of {@code hitsplats}.
	 *
	 * @param learn whether this attack can teach the XP per damage (not a special that spreads its
	 *              XP over hitsplats on two ticks)
	 * @return the hitsplats taken out; empty when the XP explains them all or there isn't enough to tell
	 */
	List<Integer> splitOff(List<Integer> hitsplats, int xp, CombatType type, boolean learn)
	{
		return splitOff(hitsplats, xp, type, learn, -1, -1);
	}

	List<Integer> splitOff(List<Integer> hitsplats, int xp, CombatType type, boolean learn, int hitTick)
	{
		return splitOff(hitsplats, xp, type, learn, hitTick, -1);
	}

	/**
	 * Like {@link #splitOff(List, int, CombatType, boolean)}, but an attack that comes before the XP
	 * per damage is known waits for {@link #catchUp} instead of going unchecked.
	 */
	List<Integer> splitOff(List<Integer> hitsplats, int xp, CombatType type, boolean learn, int hitTick, int npcIndex)
	{
		int sum = 0;
		for (int hit : hitsplats)
		{
			sum += hit;
		}
		if (xp <= 0)
		{
			// A miss: what did damage on its tick isn't the attack's
			return givesXp && learn && sum <= SMALL_HIT ? removeExcess(hitsplats, sum) : Collections.emptyList();
		}
		if (sum <= 0)
		{
			return Collections.emptyList();
		}
		List<Double> samples = ratios.computeIfAbsent(type, t -> new ArrayList<>());
		Double xpPerDamage = xpPerDamage(type);
		int sample = -1;
		if (learn && samples.size() < MAX_SAMPLES)
		{
			sample = samples.size();
			samples.add(xp / (double) sum);
		}
		if (xpPerDamage == null && hitTick >= 0 && hitsplats.size() >= 2)
		{
			waiting.add(new Waiting(hitTick, hitsplats, xp, type, npcIndex, sample));
		}
		if (xpPerDamage == null || hitsplats.size() < 2)
		{
			return Collections.emptyList();
		}
		List<Integer> removed = removeExcess(hitsplats, sum - xp / xpPerDamage);
		relearn(type, sample, xp, hitsplats, removed);
		return removed;
	}

	/** Corrects what an attack taught about the XP per damage, now that some of its hitsplats weren't its own. */
	private void relearn(CombatType type, int sample, int xp, List<Integer> own, List<Integer> removed)
	{
		int damage = own.stream().mapToInt(Integer::intValue).sum();
		if (sample >= 0 && !removed.isEmpty() && damage > 0)
		{
			ratios.get(type).set(sample, xp / (double) damage);
		}
	}

	/**
	 * Checks the attacks that came before their style's XP per damage was known, now that it is.
	 * Their hitsplat lists are changed in place (so whatever shares them sees the change).
	 *
	 * @return what was split off, by the tick its hitsplats landed on
	 */
	List<Split> catchUp()
	{
		return check(false);
	}

	/**
	 * At the end of a fight: checks the attacks still waiting with the best rate there is (a fight too
	 * short to learn the rate uses the boss table's bonus).
	 */
	List<Split> flush()
	{
		return check(true);
	}

	private List<Split> check(boolean bestGuess)
	{
		List<Split> splits = new ArrayList<>();
		Iterator<Waiting> it = waiting.iterator();
		while (it.hasNext())
		{
			Waiting attack = it.next();
			Double xpPerDamage = bestGuess ? bestXpPerDamage(attack.type) : xpPerDamage(attack.type);
			if (xpPerDamage == null)
			{
				continue;
			}
			it.remove();
			int sum = 0;
			for (int hit : attack.hitsplats)
			{
				sum += hit;
			}
			List<Integer> removed = removeExcess(attack.hitsplats, sum - attack.xp / xpPerDamage);
			relearn(attack.type, attack.sample, attack.xp, attack.hitsplats, removed);
			if (!removed.isEmpty())
			{
				splits.add(new Split(attack.tick, removed, attack.npcIndex));
			}
		}
		return splits;
	}

	private static List<Integer> removeExcess(List<Integer> hitsplats, double excess)
	{
		if (excess < TOLERANCE)
		{
			return Collections.emptyList();
		}
		int[] remove = bestRemoval(hitsplats, excess);
		if (remove == null)
		{
			return Collections.emptyList();
		}
		List<Integer> removed = new ArrayList<>();
		for (int i = remove.length - 1; i >= 0; i--)
		{
			removed.add(0, hitsplats.remove(remove[i]));
		}
		return removed;
	}

	/**
	 * Indexes (ascending) of the fewest hitsplats whose total best matches the damage that isn't
	 * yours, keeping at least one; null when no choice comes within the tolerance.
	 */
	static int[] bestRemoval(List<Integer> hits, double excess)
	{
		int n = hits.size();
		if (n < 2 || n > 10)
		{
			return null;
		}
		int bestMask = 0;
		double bestError = TOLERANCE;
		int bestCount = Integer.MAX_VALUE;
		for (int mask = 1; mask < (1 << n) - 1; mask++)
		{
			int total = 0;
			int count = 0;
			for (int i = 0; i < n; i++)
			{
				if ((mask & (1 << i)) != 0)
				{
					total += hits.get(i);
					count++;
				}
			}
			double error = Math.abs(total - excess);
			if (error < bestError - 1e-9 || (Math.abs(error - bestError) < 1e-9 && count < bestCount))
			{
				bestMask = mask;
				bestError = error;
				bestCount = count;
			}
		}
		if (bestMask == 0)
		{
			return null;
		}
		int[] indexes = new int[Integer.bitCount(bestMask)];
		int k = 0;
		for (int i = 0; i < n; i++)
		{
			if ((bestMask & (1 << i)) != 0)
			{
				indexes[k++] = i;
			}
		}
		return indexes;
	}

	/** Hitsplats split off an earlier attack, and the tick they landed on. */
	static final class Split
	{
		final int tick;
		final List<Integer> hitsplats;
		/** The NPC they landed on, -1 if not known. */
		final int npcIndex;

		Split(int tick, List<Integer> hitsplats, int npcIndex)
		{
			this.tick = tick;
			this.hitsplats = hitsplats;
			this.npcIndex = npcIndex;
		}
	}

	private static final class Waiting
	{
		final int tick;
		final List<Integer> hitsplats;
		final int xp;
		final CombatType type;
		final int npcIndex;
		/** Where the XP per damage it taught is, or -1. */
		final int sample;

		Waiting(int tick, List<Integer> hitsplats, int xp, CombatType type, int npcIndex, int sample)
		{
			this.tick = tick;
			this.hitsplats = hitsplats;
			this.xp = xp;
			this.type = type;
			this.npcIndex = npcIndex;
			this.sample = sample;
		}
	}

	private static Skill[] skillsFor(CombatType type)
	{
		if (type == CombatType.RANGED)
		{
			return RANGED;
		}
		return type == CombatType.MAGIC ? MAGIC : MELEE;
	}

	private static boolean isCombat(Skill skill)
	{
		for (Skill combat : ALL)
		{
			if (combat == skill)
			{
				return true;
			}
		}
		return false;
	}

	private static double median(List<Double> values)
	{
		List<Double> sorted = new ArrayList<>(values);
		Collections.sort(sorted);
		int mid = sorted.size() / 2;
		return sorted.size() % 2 == 1 ? sorted.get(mid) : (sorted.get(mid - 1) + sorted.get(mid)) / 2;
	}
}
