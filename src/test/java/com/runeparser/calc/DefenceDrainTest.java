package com.runeparser.calc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

/** The defence reductions, against numbers worked out by hand from the OSRS Wiki's rules. */
public class DefenceDrainTest
{
	private static MonsterStats monster(int defence, int magic, Integer lowest, String... attributes)
	{
		MonsterStats m = new MonsterStats();
		m.setName("Test boss");
		m.setIds(new int[]{1});
		m.setDefenceLevel(defence);
		m.setMagicLevel(magic);
		m.setDmagic(50);
		m.setMinDefence(lowest);
		m.setAttributes(Arrays.asList(attributes));
		return m;
	}

	private static DefenceDrain special(DefenceDrain before, String weapon, MonsterStats target, Integer... hits)
	{
		return before.afterSpecial(Loadout.normalize(weapon), Arrays.asList(hits), target, 1.0);
	}

	private static int defence(MonsterStats target, DefenceDrain drain)
	{
		return target.defenceLevelAt(1.0, drain);
	}

	@Test
	public void warhammersTakeAShareOfWhatsLeft()
	{
		MonsterStats graardor = monster(250, 80, null);
		DefenceDrain first = special(DefenceDrain.NONE, "Dragon warhammer", graardor, 40);
		assertEquals(175, defence(graardor, first));
		// 30% of 175 is 52
		assertEquals(123, defence(graardor, special(first, "Dragon warhammer", graardor, 40)));
		// 35% of 175 is 61
		assertEquals(114, defence(graardor, special(first, "Elder maul", graardor, 40)));
	}

	@Test
	public void aMissTakesNothing()
	{
		MonsterStats graardor = monster(250, 80, null);
		assertSame(DefenceDrain.NONE, special(DefenceDrain.NONE, "Dragon warhammer", graardor, 0));
		assertSame(DefenceDrain.NONE, special(DefenceDrain.NONE, "Abyssal whip", graardor, 30));
	}

	@Test
	public void theBandosGodswordTakesItsDamage()
	{
		MonsterStats graardor = monster(250, 80, null);
		assertEquals(187, defence(graardor, special(DefenceDrain.NONE, "Bandos godsword", graardor, 63)));
		assertEquals(0, defence(monster(40, 80, null), special(DefenceDrain.NONE, "Bandos godsword", monster(40, 80, null), 63)));
	}

	@Test
	public void demonbaneSpecialsTakeMoreFromDemons()
	{
		MonsterStats demon = monster(200, 100, null, "demon");
		MonsterStats other = monster(200, 100, null);
		assertEquals(200 - 21, defence(demon, special(DefenceDrain.NONE, "Arclight", demon, 10)));
		assertEquals(200 - 11, defence(other, special(DefenceDrain.NONE, "Arclight", other, 10)));
		assertEquals(200 - 31, defence(demon, special(DefenceDrain.NONE, "Emberlight", demon, 10)));
	}

	@Test
	public void ralosTakesAnEighthOfMagicForEachHitThatLands()
	{
		MonsterStats m = monster(200, 100, null);
		assertEquals(200 - 24, defence(m, special(DefenceDrain.NONE, "Tonalztics of ralos", m, 10, 20)));
		assertEquals(200 - 12, defence(m, special(DefenceDrain.NONE, "Tonalztics of ralos", m, 0, 20)));
	}

	@Test
	public void theAccursedSceptreWorksOnce()
	{
		MonsterStats m = monster(200, 100, null);
		DefenceDrain once = special(DefenceDrain.NONE, "Accursed sceptre (a)", m, 30);
		assertEquals(170, defence(m, once));
		assertEquals(85, m.magicDefenceLevel(once));
		assertEquals(once, special(once, "Accursed sceptre (a)", m, 30));
	}

	@Test
	public void magicDrains()
	{
		MonsterStats m = monster(200, 100, null);
		assertEquals(70, m.magicDefenceLevel(special(DefenceDrain.NONE, "Seercull", m, 30)));
		assertEquals(50, special(DefenceDrain.NONE, "Eye of ayak", m, 80).getMagicBonus());
	}

	@Test
	public void bossesHaveALowestDefence()
	{
		MonsterStats sotetseg = monster(200, 250, 100);
		DefenceDrain drain = DefenceDrain.NONE;
		for (int i = 0; i < 5; i++)
		{
			drain = special(drain, "Dragon warhammer", sotetseg, 50);
		}
		assertEquals(100, defence(sotetseg, drain));
		MonsterStats verzik = monster(200, 400, 200);
		assertEquals(200, defence(verzik, special(DefenceDrain.NONE, "Elder maul", verzik, 50)));
	}

	@Test
	public void aFallingDefenceIsNotHeldUpByTheLimit()
	{
		// Vardorvis: can't be drained, but his own defence falls with his hitpoints
		MonsterStats vardorvis = monster(215, 215, 215);
		vardorvis.setDefenceLevelAtZeroHp(145);
		assertEquals(180, vardorvis.defenceLevelAt(0.5, DefenceDrain.NONE));
	}

	@Test
	public void lessDefenceMeansBetterAccuracy()
	{
		MonsterStats graardor = monster(250, 80, null);
		Loadout whip = Loadout.builder().attackLevel(99).strengthLevel(99).slashBonus(100).strengthBonus(100)
			.weaponCategory(WeaponCategory.WHIP).styleIndex(0).weaponName("Abyssal whip").attackSpeed(4).build();
		CalcOptions drained = CalcOptions.builder().drain(special(DefenceDrain.NONE, "Dragon warhammer", graardor, 40)).build();
		int before = DamageCalculator.compute(whip, graardor, 1.0, CalcOptions.builder().build()).getDefenceRoll();
		int after = DamageCalculator.compute(whip, graardor, 1.0, drained).getDefenceRoll();
		assertEquals((250 + 9) * 64, before);
		assertEquals((175 + 9) * 64, after);
		assertTrue(after < before);
	}
}
