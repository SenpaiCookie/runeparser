package com.runeparser.calc;

import lombok.Value;

/**
 * Whether another stance on the same weapon would have done more damage against the target, like
 * a scythe on crush against a boss weak to slash, or accurate instead of rapid on a bow. Only for
 * reviewing a fight afterwards: nothing here is shown while fighting.
 *
 * Only stances of the same kind are compared (melee with melee, ranged with ranged, magic with
 * magic): a staff's melee buttons aren't an alternative to its autocast. Damage is compared per
 * tick, so rapid's faster attacks count.
 */
public final class StanceAdvisor
{
	/** Smaller differences aren't worth pointing out. */
	static final double MIN_GAIN = 0.05;
	/** Styles 4 and 5 are autocast and defensive autocast. */
	private static final int STYLE_SLOTS = 6;

	private StanceAdvisor()
	{
	}

	@Value
	public static class Advice
	{
		/** The better stance, e.g. "slash / aggressive". */
		String style;
		/** How much more damage per tick it averages, in percent. */
		int gainPercent;
	}

	/**
	 * @param used the model of the attack as it was made
	 * @return the weapon's best other stance against this target when it averages at least 5% more
	 * damage per tick; null when the stance used was (close to) the best, or it can't be worked out
	 */
	public static Advice better(Loadout loadout, AttackModel used, MonsterStats target, double hpFraction, CalcOptions options)
	{
		WeaponCategory category = loadout.getWeaponCategory();
		CombatStyle usedStyle = loadout.getStyle();
		if (category == null || usedStyle == null || used == null || !used.isSupported() || loadout.getAttackSpeed() <= 0)
		{
			return null;
		}
		double usedRate = used.expectedDamage() / loadout.getAttackSpeed();
		if (usedRate <= 0)
		{
			return null;
		}
		int weaponSpeed = loadout.getAttackSpeed() + (usedStyle.getStance() == Stance.RAPID ? 1 : 0);

		CombatStyle bestStyle = null;
		double bestRate = usedRate;
		for (int index = 0; index < STYLE_SLOTS; index++)
		{
			CombatStyle style = category.styleAt(index);
			if (style == null || style.equals(usedStyle) || kind(style.getType()) != kind(usedStyle.getType()))
			{
				continue;
			}
			int speed = Math.max(1, weaponSpeed - (style.getStance() == Stance.RAPID ? 1 : 0));
			Loadout other = loadout.toBuilder().styleIndex(index).attackSpeed(speed).build();
			AttackModel model = DamageCalculator.compute(other, target, hpFraction, options);
			if (!model.isSupported())
			{
				continue;
			}
			double rate = model.expectedDamage() / speed;
			if (rate > bestRate)
			{
				bestRate = rate;
				bestStyle = style;
			}
		}
		if (bestStyle == null || bestRate < usedRate * (1 + MIN_GAIN))
		{
			return null;
		}
		return new Advice(bestStyle.describe(), (int) Math.round(100 * (bestRate / usedRate - 1)));
	}

	/** Melee, ranged or magic. */
	private static int kind(CombatType type)
	{
		return type.isMelee() ? 0 : type == CombatType.RANGED ? 1 : 2;
	}
}
