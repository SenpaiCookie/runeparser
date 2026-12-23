package com.runeparser.calc;

import java.util.List;
import lombok.Value;

/**
 * How far the player's special attacks have lowered a monster's defences, in levels (and in points for
 * its magic defence bonus). The rules and each boss's lowest defence are the OSRS Wiki DPS
 * calculator's.
 *
 * Not known, so not counted: what teammates' special attacks lowered, the Vulnerability spell, and
 * the level a minute monsters get back.
 */
@Value
public class DefenceDrain
{
	public static final DefenceDrain NONE = new DefenceDrain(0, 0, 0, false);

	int defence;
	int magic;
	int magicBonus;
	/** The accursed sceptre's special only works on a target once. */
	boolean accursed;

	/**
	 * This drain after another of the player's special attacks landed.
	 *
	 * @param weapon     the special attack's weapon, normalized as {@link Loadout#getWeaponKey()}
	 * @param hits       its hitsplats; one that didn't hit lowers nothing
	 * @param hpFraction the target's remaining hitpoints between 0 and 1
	 */
	public DefenceDrain afterSpecial(String weapon, List<Integer> hits, MonsterStats target, double hpFraction)
	{
		int damage = 0;
		int landed = 0;
		for (int hit : hits)
		{
			damage += hit;
			landed += hit > 0 ? 1 : 0;
		}
		if (landed == 0)
		{
			return this;
		}

		int base = target.defenceLevelAt(hpFraction);
		int now = target.defenceLevelAt(hpFraction, this);
		int magicNow = target.magicDefenceLevel(this);
		if (weapon.startsWith("dragonwarhammer"))
		{
			return lowerDefence(target, hpFraction, now * 3 / 10);
		}
		if (weapon.startsWith("eldermaul"))
		{
			return lowerDefence(target, hpFraction, now * 35 / 100);
		}
		if (weapon.startsWith("bandosgodsword"))
		{
			return lowerDefence(target, hpFraction, damage);
		}
		if (weapon.startsWith("arclight"))
		{
			return lowerDefence(target, hpFraction, base * (target.hasAttribute("demon") ? 2 : 1) / 20 + 1);
		}
		if (weapon.startsWith("emberlight"))
		{
			return lowerDefence(target, hpFraction, base * (target.hasAttribute("demon") ? 3 : 1) / 20 + 1);
		}
		if (weapon.startsWith("tonalzticsofralos"))
		{
			// Each of its hits lowers defence by an eighth of the target's Magic level
			return lowerDefence(target, hpFraction, landed * (target.getMagicLevel() / 8));
		}
		if (weapon.startsWith("seercull"))
		{
			return new DefenceDrain(defence, magic + Math.min(damage, magicNow), magicBonus, accursed);
		}
		if (weapon.startsWith("accursedsceptre") && !accursed)
		{
			DefenceDrain lowered = lowerDefence(target, hpFraction, now - now * 17 / 20);
			return new DefenceDrain(lowered.defence, magic + magicNow - magicNow * 17 / 20, magicBonus, true);
		}
		if (weapon.startsWith("eyeofayak") && target.getDmagic() > 0)
		{
			return new DefenceDrain(defence, magic, Math.min(target.getDmagic(), magicBonus + damage), accursed);
		}
		return this;
	}

	private DefenceDrain lowerDefence(MonsterStats target, double hpFraction, int amount)
	{
		int before = target.defenceLevelAt(hpFraction, this);
		int after = target.defenceLevelAt(hpFraction, new DefenceDrain(defence + amount, magic, magicBonus, accursed));
		// Only what it really lowered: levels under the boss's lowest defence don't add up
		return new DefenceDrain(defence + before - after, magic, magicBonus, accursed);
	}
}
