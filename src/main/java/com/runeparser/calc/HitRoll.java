package com.runeparser.calc;

import java.util.Arrays;
import java.util.function.IntUnaryOperator;

/**
 * The damage distribution of one hitsplat: an accuracy roll, then (if it hits) a damage roll, usually
 * uniform between two numbers, that the target can change (flat armour, a damage limit).
 *
 * An accurate roll of 0 deals 1 instead, as the OSRS Wiki DPS formulas model it, so a 0 hitsplat means
 * the accuracy roll failed or the target's armour took it all.
 */
public final class HitRoll
{
	private final double accuracy;
	/** The chance of each damage, given that the roll hit; the last one isn't 0. */
	private final double[] chances;

	private HitRoll(double accuracy, double[] chances)
	{
		this.accuracy = accuracy;
		this.chances = chances;
	}

	public static HitRoll uniform(double accuracy, int maxHit)
	{
		return range(accuracy, 0, maxHit);
	}

	public static HitRoll range(double accuracy, int min, int max)
	{
		int lo = Math.max(0, min);
		int hi = Math.max(lo, max);
		double[] chances = new double[hi + 1];
		for (int roll = lo; roll <= hi; roll++)
		{
			// Only a weapon that can't hit at all has a max hit of 0
			chances[hi == 0 ? 0 : Math.max(1, roll)] += 1.0 / (hi - lo + 1);
		}
		return new HitRoll(accuracy, chances);
	}

	/** One hit or, this often, another one instead (an enchanted bolt whose effect goes off). */
	static HitRoll either(double chance, HitRoll sometimes, HitRoll otherwise)
	{
		double accuracy = chance * sometimes.accuracy + (1 - chance) * otherwise.accuracy;
		if (accuracy <= 0)
		{
			return otherwise;
		}
		double[] chances = new double[Math.max(sometimes.chances.length, otherwise.chances.length)];
		for (int damage = 0; damage < chances.length; damage++)
		{
			chances[damage] = (chance * sometimes.accuracy * sometimes.chanceOf(damage)
				+ (1 - chance) * otherwise.accuracy * otherwise.chanceOf(damage)) / accuracy;
		}
		return new HitRoll(accuracy, trimmed(chances));
	}

	private double chanceOf(int damage)
	{
		return damage < chances.length ? chances[damage] : 0;
	}

	public double getAccuracy()
	{
		return accuracy;
	}

	/** The most it can deal. */
	public int getMaxHit()
	{
		return chances.length - 1;
	}

	/** The least it deals when it deals anything. */
	public int getMinHit()
	{
		for (int damage = 1; damage < chances.length; damage++)
		{
			if (chances[damage] > 0)
			{
				return damage;
			}
		}
		return 0;
	}

	/** Armour that takes a fixed amount off every hit; negative armour adds to it. */
	public HitRoll withFlatArmour(int armour)
	{
		return armour == 0 ? this : map(damage -> Math.max(0, damage - armour));
	}

	/** A target that only takes a part of the damage, at least 1. */
	public HitRoll dividedBy(int divisor)
	{
		return map(damage -> damage == 0 ? 0 : Math.max(1, damage / divisor));
	}

	private HitRoll map(IntUnaryOperator change)
	{
		double[] changed = new double[change.applyAsInt(getMaxHit()) + 1];
		for (int damage = 0; damage < chances.length; damage++)
		{
			changed[change.applyAsInt(damage)] += chances[damage];
		}
		return new HitRoll(accuracy, changed);
	}

	/** Hits above a limit are rolled again between two lower numbers (Zulrah). */
	public HitRoll rerollingAbove(int limit, int from, int to)
	{
		if (getMaxHit() <= limit)
		{
			return this;
		}
		double[] changed = new double[Math.max(limit, to) + 1];
		for (int damage = 0; damage < chances.length; damage++)
		{
			if (damage <= limit)
			{
				changed[damage] += chances[damage];
				continue;
			}
			for (int again = from; again <= to; again++)
			{
				changed[again] += chances[damage] / (to - from + 1);
			}
		}
		return new HitRoll(accuracy, trimmed(changed));
	}

	/** The lower of the hit and a roll between 0 and a limit (Verzik's first phase). */
	public HitRoll limitedTo(int limit)
	{
		double[] changed = new double[Math.min(getMaxHit(), limit) + 1];
		for (int damage = 0; damage < chances.length; damage++)
		{
			for (int roll = 0; roll <= limit; roll++)
			{
				changed[Math.min(damage, roll)] += chances[damage] / (limit + 1);
			}
		}
		return new HitRoll(accuracy, changed);
	}

	private static double[] trimmed(double[] chances)
	{
		int length = chances.length;
		while (length > 1 && chances[length - 1] == 0)
		{
			length--;
		}
		return Arrays.copyOf(chances, length);
	}

	/** The chance that it deals damage. */
	public double chanceToDamage()
	{
		return accuracy * (1 - chances[0]);
	}

	/** Mean damage, given that it deals any. */
	public double meanOnHit()
	{
		return chances[0] == 1 ? 0 : moment(1) / (1 - chances[0]);
	}

	/** Variance of the damage, given that it deals any. */
	public double varianceOnHit()
	{
		double mean = meanOnHit();
		return chances[0] == 1 ? 0 : Math.max(0, moment(2) / (1 - chances[0]) - mean * mean);
	}

	/** Expected damage of the hitsplat, misses included. */
	public double expectedDamage()
	{
		return accuracy * moment(1);
	}

	/** Variance of the hitsplat's damage, misses included. */
	public double damageVariance()
	{
		double mean = expectedDamage();
		return Math.max(0, accuracy * moment(2) - mean * mean);
	}

	/** E[D^power], given that the roll hit. */
	private double moment(int power)
	{
		double sum = 0;
		for (int damage = 1; damage < chances.length; damage++)
		{
			sum += chances[damage] * (power == 1 ? damage : (double) damage * damage);
		}
		return sum;
	}
}
