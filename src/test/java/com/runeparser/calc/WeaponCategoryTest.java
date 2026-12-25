package com.runeparser.calc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;
import org.junit.Test;

public class WeaponCategoryTest
{
	/** The game's names for the buttons of every kind of weapon we have, from its own table on 2026-12-23. */
	private static final String[][] GAME = {
		{"0", "Accurate", "Aggressive", null, "Defensive"},
		{"1", "Accurate", "Aggressive", "Aggressive", "Defensive"},
		{"2", "Accurate", "Aggressive", null, "Defensive"},
		{"3", "Ranging", "Ranging", null, "Longrange"},
		{"4", "Accurate", "Aggressive", "Controlled", "Defensive"},
		{"5", "Ranging", "Ranging", null, "Longrange"},
		{"9", "Accurate", "Aggressive", "Controlled", "Defensive"},
		{"10", "Accurate", "Aggressive", "Aggressive", "Defensive"},
		{"11", "Accurate", "Aggressive", "Aggressive", "Defensive"},
		{"12", "Controlled", "Aggressive", null, "Defensive"},
		{"13", "Accurate", "Aggressive", null, "Defensive"},
		{"14", "Accurate", "Aggressive", "Aggressive", "Defensive"},
		{"15", "Controlled", "Controlled", "Controlled", "Defensive"},
		{"16", "Accurate", "Aggressive", "Controlled", "Defensive"},
		{"17", "Accurate", "Aggressive", "Aggressive", "Defensive"},
		{"18", "Accurate", "Aggressive", null, "Defensive", "Casting", "Defensive"},
		{"19", "Ranging", "Ranging", null, "Longrange"},
		{"20", "Accurate", "Controlled", null, "Defensive"},
		{"21", "Accurate", "Aggressive", null, "Defensive", "Casting", "Defensive"},
		{"24", "Casting", "Casting", null, "Defensive"},
		{"25", "Accurate", "Aggressive", "Controlled", "Defensive"},
		{"27", "Aggressive", "Aggressive", null, "Aggressive"},
		{"28", "Accurate", null, null, null},
		{"29", "Casting", "Casting", null, "Defensive"},
		{"30", "Accurate", "Aggressive", "Aggressive", "Defensive"},
		{"37", "Casting", "Casting", null, "Defensive"},
	};

	/** The game has six for each, whatever the weapon. */
	private static String[] buttons(String[] row)
	{
		return Arrays.copyOf(Arrays.copyOfRange(row, 1, row.length), 6);
	}

	@Test
	public void everyCategoryIsTheOneTheGameHas()
	{
		Set<WeaponCategory> seen = EnumSet.noneOf(WeaponCategory.class);
		for (String[] row : GAME)
		{
			WeaponCategory category = WeaponCategory.fromVarbit(Integer.parseInt(row[0]));
			assertNotNull(row[0], category);
			assertTrue(row[0] + " as " + category, category.agreesWith(buttons(row)));
			seen.add(category);
		}
		assertEquals(EnumSet.allOf(WeaponCategory.class), seen);
		// Not worked out: they'd get no numbers
		assertNull(WeaponCategory.fromVarbit(23));
		assertNull(WeaponCategory.fromVarbit(26));
	}

	@Test
	public void theShadowIsMagicOnEveryButton()
	{
		WeaponCategory shadow = WeaponCategory.fromVarbit(24);
		for (int button : new int[]{0, 1, 3})
		{
			assertEquals(CombatType.MAGIC, shadow.styleAt(button).getType());
		}
	}

	@Test
	public void anotherKindOfWeaponIsNoticedWhateverButtonYouUse()
	{
		String[] staff = {"Casting", "Casting", null, "Defensive", null, null};
		String[] whip = {"Accurate", "Controlled", null, "Defensive", null, null};
		assertFalse("Both have a Defensive one", WeaponCategory.BANNER.agreesWith(staff));
		assertFalse(WeaponCategory.POWERED_STAFF.agreesWith(whip));
		assertFalse(WeaponCategory.BOW.agreesWith(whip));
		assertFalse("A button we don't have", WeaponCategory.WHIP.agreesWith(new String[]{"Accurate", "Controlled", "Aggressive", "Defensive"}));
		assertFalse("A button the game doesn't have", WeaponCategory.STAFF.agreesWith(new String[]{"Accurate", "Aggressive", null, "Defensive"}));
		assertFalse("A new name", WeaponCategory.WHIP.agreesWith(new String[]{"Accurate", "Reckless", null, "Defensive"}));
	}
}
