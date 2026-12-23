package com.runeparser.calc;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Compares what landed with what the model expected. Every hitsplat is an independent random
 * variable with a known mean and variance, so the total is close to normal and a z-score gives
 * the percentile without needing anyone else's data.
 */
public final class LuckCalculator
{
	private LuckCalculator()
	{
	}

	public static LuckResult summarize(List<ObservedAttack> attacks)
	{
		int counted = 0;
		int special = 0;
		int unsupported = 0;
		int ambiguous = 0;
		Map<String, Integer> reasons = new LinkedHashMap<>();

		int damage = 0;
		double expectedDamage = 0;
		double damageVariance = 0;

		int hits = 0;
		int rollCount = 0;
		double expectedHits = 0;
		double hitVariance = 0;

		double damageOnHit = 0;
		double expectedOnHit = 0;
		double varianceOnHit = 0;

		int maxObserved = 0;
		int maxModel = 0;
		boolean mismatch = false;

		for (ObservedAttack attack : attacks)
		{
			AttackModel model = attack.getModel();
			if (attack.isSpecial())
			{
				special++;
				continue;
			}
			if (!model.isSupported())
			{
				unsupported++;
				reasons.merge(model.getUnsupportedReason(), 1, Integer::sum);
				continue;
			}
			if (attack.getNoLuckReason() != null)
			{
				// Setup DPS uses it, luck doesn't
				unsupported++;
				reasons.merge(attack.getNoLuckReason(), 1, Integer::sum);
				continue;
			}
			if (attack.getHitsplats().size() != model.getRolls().size())
			{
				// Two attacks landing on one tick, or a multi-hit we don't know about
				ambiguous++;
				continue;
			}

			counted++;

			// Pair the biggest hitsplat with the roll that has the biggest max hit
			List<Integer> splats = new ArrayList<>(attack.getHitsplats());
			splats.sort(Comparator.reverseOrder());
			List<HitRoll> rolls = new ArrayList<>(model.getRolls());
			rolls.sort(Comparator.comparingInt(HitRoll::getMaxHit).reversed());

			for (int i = 0; i < rolls.size(); i++)
			{
				HitRoll roll = rolls.get(i);
				int splat = splats.get(i);

				rollCount++;
				damage += splat;
				expectedDamage += roll.expectedDamage();
				damageVariance += roll.damageVariance();
				expectedHits += roll.chanceToDamage();
				hitVariance += roll.chanceToDamage() * (1 - roll.chanceToDamage());
				maxObserved = Math.max(maxObserved, splat);
				maxModel = Math.max(maxModel, roll.getMaxHit());

				if (splat > 0)
				{
					hits++;
					damageOnHit += splat;
					expectedOnHit += roll.meanOnHit();
					varianceOnHit += roll.varianceOnHit();
					if (splat > roll.getMaxHit() || splat < roll.getMinHit())
					{
						mismatch = true;
					}
				}
			}
		}

		return LuckResult.builder()
			.attacksCounted(counted)
			.specialAttacks(special)
			.unsupportedAttacks(unsupported)
			.ambiguousAttacks(ambiguous)
			.unsupportedReasons(reasons)
			.damage(damage)
			.expectedDamage(expectedDamage)
			.damageStdDev(Math.sqrt(damageVariance))
			.damagePercentile(percentile(damage, expectedDamage, damageVariance))
			.hits(hits)
			.rolls(rollCount)
			.expectedHits(expectedHits)
			.accuracyPercentile(percentile(hits, expectedHits, hitVariance))
			.damageRollPercentile(percentile(damageOnHit, expectedOnHit, varianceOnHit))
			.maxHitObserved(maxObserved)
			.maxHitModel(maxModel)
			.modelMismatch(mismatch)
			.build();
	}

	/**
	 * Normal approximation with a continuity correction, since damage and hit counts are integers.
	 */
	static double percentile(double actual, double expected, double variance)
	{
		if (variance <= 0)
		{
			return 50;
		}
		double diff = actual - expected;
		double corrected = diff > 0 ? Math.max(0, diff - 0.5) : Math.min(0, diff + 0.5);
		return 100 * normalCdf(corrected / Math.sqrt(variance));
	}

	static double normalCdf(double z)
	{
		return 0.5 * erfc(-z / Math.sqrt(2));
	}

	/** Complementary error function, fractional error below 1.2e-7 (Numerical Recipes erfcc). */
	private static double erfc(double x)
	{
		double z = Math.abs(x);
		double t = 1 / (1 + 0.5 * z);
		double ans = t * Math.exp(-z * z - 1.26551223 + t * (1.00002368 + t * (0.37409196 + t * (0.09678418
			+ t * (-0.18628806 + t * (0.27886807 + t * (-1.13520398 + t * (1.48851587
			+ t * (-0.82215223 + t * 0.17087277)))))))));
		return x >= 0 ? ans : 2 - ans;
	}
}
