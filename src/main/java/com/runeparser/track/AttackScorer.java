package com.runeparser.track;

import com.runeparser.calc.AttackModel;
import com.runeparser.calc.CalcOptions;
import com.runeparser.calc.DamageCalculator;
import com.runeparser.calc.DefenceDrain;
import com.runeparser.calc.MonsterRepository;
import com.runeparser.calc.MonsterStats;
import com.runeparser.calc.ObservedAttack;
import com.runeparser.calc.StanceAdvisor;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Works out what each of a fight's attacks should have done, once the fight is over. Only then is it
 * known which version of the boss it was (Awakened bosses share NPC ids with the normal ones), which
 * hitsplats were really the attack's, and which special attacks had lowered the boss's defence by then.
 *
 * Notes the results on the timeline: max hit and accuracy, a better stance, attacks that couldn't do
 * anything, and every time the boss's defence dropped.
 */
final class AttackScorer
{
	/** An attack with its model, in the order they were made. */
	static final class Scored
	{
		final TrackedAttack attack;
		final ObservedAttack observed;

		Scored(TrackedAttack attack, ObservedAttack observed)
		{
			this.attack = attack;
			this.observed = observed;
		}
	}

	private final MonsterRepository monsters;

	AttackScorer(MonsterRepository monsters)
	{
		this.monsters = monsters;
	}

	/**
	 * @param mode     the mode the kill was in, e.g. "Awakened"; null for most
	 * @param timeline gets an event for each time the boss's defence was lowered
	 */
	List<Scored> score(List<TrackedAttack> attacks, String mode, List<TimelineEvent> timeline)
	{
		List<TrackedAttack> inOrder = new ArrayList<>(attacks);
		inOrder.sort(Comparator.comparingInt(a -> a.getAttack().getTick()));

		Map<Integer, DefenceDrain> drains = new HashMap<>();
		// NPC index -> the phase it was in
		Map<Integer, MonsterStats> phases = new HashMap<>();
		// Special attacks whose hitsplats haven't landed yet when the next attacks are made
		List<TrackedAttack> landing = new ArrayList<>();
		List<Scored> scored = new ArrayList<>();
		for (int i = 0; i < inOrder.size(); i++)
		{
			TrackedAttack attack = inOrder.get(i);
			int tick = attack.getAttack().getTick();
			landing.removeIf(special ->
			{
				boolean landed = special.getHit().getTick() <= tick;
				if (landed)
				{
					lowerDefence(special, mode, drains, timeline);
				}
				return landed;
			});
			MonsterStats phase = attack.getStats();
			if (phase != null && phases.put(attack.getAttack().getIndex(), phase) != phase && phase.startsWithFreshStats())
			{
				drains.remove(attack.getAttack().getIndex());
			}
			TrackedAttack next = i + 1 < inOrder.size() ? inOrder.get(i + 1) : null;
			scored.add(score(attack, mode, drains, isCutShort(attack, next)));
			if (attack.isSpecial())
			{
				landing.add(attack);
			}
		}
		for (TrackedAttack special : landing)
		{
			lowerDefence(special, mode, drains, timeline);
		}
		return scored;
	}

	/**
	 * Whether the next attack came before this one's weapon was ready again. Ocellus' void chain does that, and
	 * takes as much off the damage of the attack as off the time after it.
	 */
	private static boolean isCutShort(TrackedAttack attack, TrackedAttack next)
	{
		return next != null && !next.isSpecial() && !attack.isSpecial()
			&& next.getAttack().getTick() - attack.getAttack().getTick() < attack.getLoadout().getAttackSpeed();
	}

	private Scored score(TrackedAttack attack, String mode, Map<Integer, DefenceDrain> drains, boolean cutShort)
	{
		MonsterStats stats = monsters.inMode(attack.getStats(), mode);
		CalcOptions options = attack.getOptions().toBuilder()
			.drain(drains.getOrDefault(attack.getAttack().getIndex(), DefenceDrain.NONE))
			.build();
		String unmodelled = stats == null ? "no stats for this boss yet"
			: cutShort ? "the next attack came sooner than the weapon's speed allows" : attack.getUnmodelled();
		AttackModel model = unmodelled != null
			? AttackModel.unsupported(unmodelled, attack.getLoadout().getStyle())
			: DamageCalculator.compute(attack.getLoadout(), stats, attack.getHpFraction(), options);

		TimelineEvent event = attack.getAttack();
		String wasted = stats != null && stats.getImmune() != null ? stats.getImmune() : attack.getProtection();
		if (wasted != null && attack.damage() == 0)
		{
			event.setImmune(wasted);
			// Not a miss: it says nothing about luck or what the setup does
			model = AttackModel.unsupported(wasted, model.getStyle());
		}
		if (model.isSupported())
		{
			attack.getHit().setMaxHit(model.getMaxHit());
			attack.getHit().setAccuracy(Math.round(model.getRolls().get(0).getAccuracy() * 1000) / 1000.0);
			StanceAdvisor.Advice advice = attack.isSpecial() ? null
				: StanceAdvisor.better(attack.getLoadout(), model, stats, attack.getHpFraction(), options);
			if (advice != null)
			{
				event.setBetter(advice.getStyle());
				event.setGain(advice.getGainPercent());
			}
		}
		return new Scored(attack, new ObservedAttack(model, attack.getHitsplats(), attack.isSpecial(),
			stats == null ? null : stats.noLuckReason()));
	}

	private void lowerDefence(TrackedAttack special, String mode, Map<Integer, DefenceDrain> drains, List<TimelineEvent> timeline)
	{
		MonsterStats stats = monsters.inMode(special.getStats(), mode);
		if (stats == null || stats.getDefenceLevel() <= 0)
		{
			return;
		}
		Integer index = special.getAttack().getIndex();
		DefenceDrain before = drains.getOrDefault(index, DefenceDrain.NONE);
		DefenceDrain after = before.afterSpecial(special.getLoadout().getWeaponKey(), special.getHitsplats(), stats, special.getHpFraction());
		if (after.equals(before))
		{
			return;
		}
		drains.put(index, after);
		int from = stats.defenceLevelAt(special.getHpFraction(), before);
		int to = stats.defenceLevelAt(special.getHpFraction(), after);
		if (to < from)
		{
			TimelineEvent lowered = TimelineEvent.defence(special.getHit().getTick(), special.getNpcName(), from, to,
				special.getLoadout().getWeaponName());
			lowered.setIndex(index);
			timeline.add(lowered);
		}
	}
}
