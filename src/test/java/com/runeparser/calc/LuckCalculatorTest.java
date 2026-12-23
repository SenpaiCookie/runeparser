package com.runeparser.calc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import org.junit.Test;

public class LuckCalculatorTest
{
	private static AttackModel model(HitRoll... rolls)
	{
		return new AttackModel(Arrays.asList(rolls), CombatStyle.of(CombatType.SLASH, Stance.ACCURATE), null, 0, 0, 0);
	}

	@Test
	public void hitRollMomentsIncludeZeroBecomingOne()
	{
		// Max hit 3: an accurate hit deals 1, 1, 2 or 3
		HitRoll roll = HitRoll.uniform(1.0, 3);
		assertEquals(1.75, roll.meanOnHit(), 1e-9);
		assertEquals(3.75 - 1.75 * 1.75, roll.varianceOnHit(), 1e-9);

		HitRoll half = HitRoll.uniform(0.5, 3);
		assertEquals(0.875, half.expectedDamage(), 1e-9);
		assertEquals(0.5 * 3.75 - 0.875 * 0.875, half.damageVariance(), 1e-9);
	}

	@Test
	public void rangeRollHasNoZero()
	{
		HitRoll roll = HitRoll.range(1.0, 4, 6);
		assertEquals(5.0, roll.meanOnHit(), 1e-9);
		assertEquals((16 + 25 + 36) / 3.0 - 25, roll.varianceOnHit(), 1e-9);
		assertEquals(4, roll.getMinHit());
	}

	@Test
	public void flatArmourTakesTheSameOffEveryHit()
	{
		// 1, 1, 2 or 3 before armour
		HitRoll weaker = HitRoll.uniform(0.8, 3).withFlatArmour(1);
		assertEquals(2, weaker.getMaxHit());
		assertEquals("half of the accurate hits show a 0", 0.4, weaker.chanceToDamage(), 1e-9);
		assertEquals(1.5, weaker.meanOnHit(), 1e-9);
		assertEquals(0.8 * 0.75, weaker.expectedDamage(), 1e-9);

		HitRoll stronger = HitRoll.uniform(0.8, 3).withFlatArmour(-5);
		assertEquals(8, stronger.getMaxHit());
		assertEquals(6, stronger.getMinHit());
		assertEquals(0.8 * 6.75, stronger.expectedDamage(), 1e-9);
	}

	@Test
	public void damageLimitsRollAgain()
	{
		HitRoll zulrah = HitRoll.uniform(1.0, 60).rerollingAbove(50, 45, 50);
		assertEquals(50, zulrah.getMaxHit());
		// 51 to 60 become 47.5 on average
		assertEquals((1 + 50 * 51 / 2.0 + 10 * 47.5) / 61, zulrah.expectedDamage(), 1e-9);
		assertEquals(50, HitRoll.uniform(1.0, 50).rerollingAbove(50, 45, 50).getMaxHit());

		// The lower of a hit of 2 and a roll of 0 to 3: 0, 1, 2, 2
		HitRoll verzik = HitRoll.range(1.0, 2, 2).limitedTo(3);
		assertEquals(1.25, verzik.expectedDamage(), 1e-9);
		assertEquals(3, HitRoll.range(1.0, 30, 40).limitedTo(3).getMaxHit());
		assertEquals(5, HitRoll.uniform(1.0, 40).dividedBy(7).getMaxHit());
	}

	@Test
	public void normalCdf()
	{
		assertEquals(0.5, LuckCalculator.normalCdf(0), 1e-7);
		assertEquals(0.975, LuckCalculator.normalCdf(1.959964), 1e-6);
		assertEquals(0.025, LuckCalculator.normalCdf(-1.959964), 1e-6);
	}

	@Test
	public void averageOutcomeIsNearFiftiethPercentile()
	{
		// Simulate many kills with the true distribution: the percentiles should be spread evenly
		Random random = new Random(42);
		HitRoll roll = HitRoll.uniform(0.6, 40);
		int below25 = 0;
		int trials = 2000;
		for (int t = 0; t < trials; t++)
		{
			List<ObservedAttack> attacks = new ArrayList<>();
			for (int i = 0; i < 40; i++)
			{
				int damage = 0;
				if (random.nextDouble() < roll.getAccuracy())
				{
					damage = Math.max(1, random.nextInt(roll.getMaxHit() + 1));
				}
				attacks.add(new ObservedAttack(model(roll), Collections.singletonList(damage), false));
			}
			if (LuckCalculator.summarize(attacks).getDamagePercentile() < 25)
			{
				below25++;
			}
		}
		double share = below25 / (double) trials;
		assertTrue("share below 25th percentile was " + share, share > 0.21 && share < 0.29);
	}

	@Test
	public void attacksOnBossesWithoutLuckCountForNothingButTheirReason()
	{
		HitRoll roll = HitRoll.uniform(0.5, 10);
		List<ObservedAttack> attacks = Arrays.asList(
			new ObservedAttack(model(roll), Collections.singletonList(5), false),
			new ObservedAttack(model(roll), Collections.singletonList(8), false, "Moia: hitpoints scale with party size (1-8)"));
		LuckResult result = LuckCalculator.summarize(attacks);
		assertEquals(1, result.getAttacksCounted());
		assertEquals(1, result.getUnsupportedAttacks());
		assertEquals(Integer.valueOf(1), result.getUnsupportedReasons().get("Moia: hitpoints scale with party size (1-8)"));
	}

	@Test
	public void excludesSpecialsUnsupportedAndAmbiguous()
	{
		HitRoll roll = HitRoll.uniform(0.5, 10);
		List<ObservedAttack> attacks = Arrays.asList(
			new ObservedAttack(model(roll), Collections.singletonList(5), false),
			new ObservedAttack(model(roll), Collections.singletonList(9), true),
			new ObservedAttack(AttackModel.unsupported("test", null), Collections.singletonList(3), false),
			new ObservedAttack(model(roll), Arrays.asList(1, 2), false)
		);
		LuckResult result = LuckCalculator.summarize(attacks);
		assertEquals(1, result.getAttacksCounted());
		assertEquals(1, result.getSpecialAttacks());
		assertEquals(1, result.getUnsupportedAttacks());
		assertEquals(1, result.getAmbiguousAttacks());
		assertEquals(5, result.getDamage());
		assertFalse(result.isModelMismatch());
	}

	@Test
	public void flagsHitsAboveTheModelMax()
	{
		HitRoll roll = HitRoll.uniform(0.5, 10);
		List<ObservedAttack> attacks = Collections.singletonList(
			new ObservedAttack(model(roll), Collections.singletonList(14), false));
		assertTrue(LuckCalculator.summarize(attacks).isModelMismatch());
	}

	@Test
	public void scytheHitsplatsPairWithTheirRolls()
	{
		// 30 / 15 / 7 max hits: a 20 can only come from the first roll, so no mismatch
		AttackModel scythe = model(HitRoll.uniform(0.5, 30), HitRoll.uniform(0.5, 15), HitRoll.uniform(0.5, 7));
		List<ObservedAttack> attacks = Collections.singletonList(
			new ObservedAttack(scythe, Arrays.asList(0, 20, 6), false));
		LuckResult result = LuckCalculator.summarize(attacks);
		assertFalse(result.isModelMismatch());
		assertEquals(2, result.getHits());
		assertEquals(3, result.getRolls());
	}
}
