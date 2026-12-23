package com.runeparser.track;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import com.runeparser.calc.CombatType;
import net.runelite.api.HeadIcon;
import net.runelite.api.gameval.SpriteID;
import org.junit.Test;

public class OverheadsTest
{
	private static String protection(CombatType type, HeadIcon icon)
	{
		return Overheads.protectionFrom(type, new int[]{SpriteID.HEADICONS_PRAYER}, new short[]{(short) icon.ordinal()});
	}

	@Test
	public void aPrayerProtectsFromItsOwnStyle()
	{
		assertEquals("Protect from Melee", protection(CombatType.CRUSH, HeadIcon.MELEE));
		assertEquals("Protect from Missiles", protection(CombatType.RANGED, HeadIcon.RANGED));
		assertEquals("Protect from Magic", protection(CombatType.MAGIC, HeadIcon.MAGIC));
		assertNull(protection(CombatType.CRUSH, HeadIcon.MAGIC));
	}

	@Test
	public void combinedIconsProtectFromBoth()
	{
		assertEquals("Protect from Magic", protection(CombatType.MAGIC, HeadIcon.RANGE_MAGE));
		assertEquals("Protect from Missiles", protection(CombatType.RANGED, HeadIcon.RANGE_MAGE));
		assertNull(protection(CombatType.SLASH, HeadIcon.RANGE_MAGE));
	}

	@Test
	public void otherIconsAndNoneProtectFromNothing()
	{
		assertNull(protection(CombatType.SLASH, HeadIcon.SMITE));
		assertNull(Overheads.protectionFrom(CombatType.SLASH, null, null));
		assertNull(Overheads.protectionFrom(CombatType.SLASH, new int[]{-1}, new short[]{0}));
		assertNull(Overheads.protectionFrom(CombatType.SLASH, new int[]{SpriteID.HEADICONS_PRAYER}, new short[]{99}));
	}
}
