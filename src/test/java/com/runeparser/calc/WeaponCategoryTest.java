package com.runeparser.calc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class WeaponCategoryTest
{
	@Test
	public void theShadowAndPartisansHaveTheirOwnCategories()
	{
		assertEquals(CombatType.MAGIC, WeaponCategory.fromVarbit(29).styleAt(0).getType());
		assertEquals(CombatType.STAB, WeaponCategory.fromVarbit(30).styleAt(0).getType());
		// The blue moon spear isn't worked out
		assertNull(WeaponCategory.fromVarbit(22));
	}

	@Test
	public void aCategoryIsCheckedAgainstTheGamesNames()
	{
		assertTrue(WeaponCategory.BOW.agreesWith(1, "Ranging"));
		assertTrue(WeaponCategory.BOW.agreesWith(3, "Longrange"));
		assertTrue(WeaponCategory.POWERED_STAFF.agreesWith(3, "Longrange"));
		assertTrue(WeaponCategory.STAFF.agreesWith(4, "Casting"));
		assertTrue(WeaponCategory.STAFF.agreesWith(5, "Defensive"));
		assertTrue(WeaponCategory.WHIP.agreesWith(1, "Controlled"));
		// A partisan's buttons on what the game says is a magic weapon
		assertFalse(WeaponCategory.PARTISAN.agreesWith(3, "Longrange"));
		assertFalse(WeaponCategory.WHIP.agreesWith(0, "Ranging"));
		assertFalse("a button we don't have", WeaponCategory.WHIP.agreesWith(2, "Aggressive"));
	}
}
