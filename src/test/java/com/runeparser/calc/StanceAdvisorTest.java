package com.runeparser.calc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import org.junit.Test;

public class StanceAdvisorTest
{
	/** A boss with no slash defence but plenty against crush. */
	private static MonsterStats weakToSlash()
	{
		MonsterStats m = new MonsterStats();
		m.setName("Test boss");
		m.setIds(new int[]{1});
		m.setSize(1);
		m.setHitpoints(500);
		m.setDefenceLevel(200);
		m.setMagicLevel(100);
		m.setDslash(0);
		m.setDcrush(300);
		m.setDstab(300);
		m.setDmagic(100);
		m.setDlight(100);
		m.setDstandard(100);
		m.setDheavy(100);
		return m;
	}

	private static Loadout.LoadoutBuilder melee()
	{
		return Loadout.builder()
			.attackLevel(99).strengthLevel(99).rangedLevel(99).magicLevel(99)
			.slashBonus(110).crushBonus(30).strengthBonus(100)
			.weaponCategory(WeaponCategory.TWO_HANDED_SWORD)
			.weaponName("Saradomin sword")
			.attackSpeed(6);
	}

	private static StanceAdvisor.Advice adviceFor(Loadout loadout, MonsterStats target)
	{
		AttackModel used = DamageCalculator.compute(loadout, target, 1.0, CalcOptions.builder().build());
		return StanceAdvisor.better(loadout, used, target, 1.0, CalcOptions.builder().build());
	}

	@Test
	public void crushOnABossWeakToSlashPointsToSlash()
	{
		// Two-handed sword style 2 is crush / aggressive
		StanceAdvisor.Advice advice = adviceFor(melee().styleIndex(2).build(), weakToSlash());
		assertNotNull(advice);
		assertTrue(advice.getStyle(), advice.getStyle().startsWith("slash"));
		assertTrue("gain " + advice.getGainPercent(), advice.getGainPercent() >= 5);
	}

	@Test
	public void theBestStanceGetsNoAdvice()
	{
		Loadout slashAggressive = melee().styleIndex(1).build();
		Loadout slashAccurate = melee().styleIndex(0).build();
		MonsterStats target = weakToSlash();
		double aggressive = DamageCalculator.compute(slashAggressive, target, 1.0, CalcOptions.builder().build()).expectedDamage();
		double accurate = DamageCalculator.compute(slashAccurate, target, 1.0, CalcOptions.builder().build()).expectedDamage();
		Loadout best = aggressive >= accurate ? slashAggressive : slashAccurate;
		assertNull(adviceFor(best, target));
	}

	@Test
	public void rapidCountsItsFasterAttacks()
	{
		Loadout accurateBow = Loadout.builder()
			.attackLevel(99).strengthLevel(99).rangedLevel(99).magicLevel(99)
			.rangedBonus(100).rangedStrengthBonus(50)
			.weaponCategory(WeaponCategory.BOW)
			.weaponName("Magic shortbow")
			.styleIndex(0)
			.attackSpeed(5)
			.build();
		StanceAdvisor.Advice advice = adviceFor(accurateBow, weakToSlash());
		assertNotNull(advice);
		assertEquals("ranged / rapid", advice.getStyle());
	}
}
