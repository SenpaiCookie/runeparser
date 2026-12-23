package com.runeparser.calc;

/**
 * What enchanted bolts add to a crossbow's hit. Now and then their effect goes off: a stronger hit that often can't
 * miss either. Chances and effects as in the OSRS Wiki's DPS calculator, for monsters.
 */
final class EnchantedBolts
{
	/** The hard Kandarin diary makes every effect a tenth more likely. */
	private static final double DIARY = 1.1;
	private static final int RUBY_LIMIT = 100;

	private EnchantedBolts()
	{
	}

	/**
	 * @param normal    the hit when the effect doesn't go off
	 * @param maxHit    its max hit
	 * @param hitpoints what the target has left
	 */
	static HitRoll apply(Loadout loadout, MonsterStats target, HitRoll normal, int maxHit, int hitpoints, CalcOptions options)
	{
		String bolts = loadout.getGear().stream().filter(item -> item.endsWith("bolts(e)")).findFirst().orElse(null);
		if (loadout.getWeaponCategory() != WeaponCategory.CROSSBOW || bolts == null)
		{
			return normal;
		}
		// The Zaryte crossbow makes what the effect does a tenth stronger, the Ascension crossbows halve its chance
		boolean zaryte = loadout.weaponStartsWith("zarytecrossbow");
		double often = (options.isKandarinHardDiary() ? DIARY : 1) * (loadout.weaponStartsWith("ascensioncrossbow") ? 0.5 : 1);
		double accuracy = normal.getAccuracy();
		int ranged = loadout.getRangedLevel();
		boolean fiery = target.hasAttribute("fiery");

		if (bolts.startsWith("diamond"))
		{
			return HitRoll.either(0.1 * often, HitRoll.uniform(1, maxHit * (zaryte ? 126 : 115) / 100), normal);
		}
		if (bolts.startsWith("ruby"))
		{
			int share = Math.min(zaryte ? RUBY_LIMIT * 11 / 10 : RUBY_LIMIT, hitpoints * (zaryte ? 22 : 20) / 100);
			return HitRoll.either(0.06 * often, HitRoll.range(1, share, share), normal);
		}
		if (bolts.startsWith("dragonstone"))
		{
			int extra = 2 * ranged / (zaryte ? 9 : 10);
			return fiery || target.hasAttribute("dragon") ? normal
				: HitRoll.either(0.06 * often, HitRoll.range(accuracy, extra, maxHit + extra), normal);
		}
		if (bolts.startsWith("onyx"))
		{
			return target.hasAttribute("undead") ? normal
				: HitRoll.either(0.11 * often, HitRoll.uniform(accuracy, maxHit * (zaryte ? 132 : 120) / 100), normal);
		}
		if (bolts.startsWith("opal"))
		{
			int extra = ranged / (zaryte ? 9 : 10);
			return HitRoll.either(0.05 * often, HitRoll.range(1, extra, maxHit + extra), normal);
		}
		if (bolts.startsWith("pearl"))
		{
			int extra = ranged / ((fiery ? 15 : 20) - (zaryte ? 2 : 0));
			return HitRoll.either(0.06 * often, HitRoll.range(1, extra, maxHit + extra), normal);
		}
		if (bolts.startsWith("jade"))
		{
			return HitRoll.either(0.06 * often, HitRoll.uniform(1, maxHit), normal);
		}
		// Sapphire, emerald and topaz change nothing about the hit itself
		return normal;
	}
}
