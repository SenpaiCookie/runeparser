package com.runeparser.track;

import com.runeparser.calc.CombatType;
import net.runelite.api.HeadIcon;
import net.runelite.api.NPC;
import net.runelite.api.gameval.SpriteID;

/**
 * The protection prayers monsters show over their heads. Only read to review a fight afterwards: an
 * attack that did nothing because it went into one wasn't a miss.
 */
final class Overheads
{
	private Overheads()
	{
	}

	/** @return the prayer that protects the NPC from this kind of attack right now, or null */
	static String protectionFrom(CombatType type, NPC npc)
	{
		return protectionFrom(type, npc.getOverheadArchiveIds(), npc.getOverheadSpriteIds());
	}

	static String protectionFrom(CombatType type, int[] archives, short[] sprites)
	{
		if (archives == null || sprites == null)
		{
			return null;
		}
		HeadIcon[] icons = HeadIcon.values();
		for (int i = 0; i < Math.min(archives.length, sprites.length); i++)
		{
			if (archives[i] == SpriteID.HEADICONS_PRAYER && sprites[i] >= 0 && sprites[i] < icons.length
				&& protects(icons[sprites[i]], type))
			{
				return type.isMelee() ? "Protect from Melee" : type == CombatType.RANGED ? "Protect from Missiles" : "Protect from Magic";
			}
		}
		return null;
	}

	private static boolean protects(HeadIcon icon, CombatType type)
	{
		switch (icon)
		{
			case MELEE:
			case DEFLECT_MELEE:
				return type.isMelee();
			case RANGED:
			case DEFLECT_RANGE:
				return type == CombatType.RANGED;
			case MAGIC:
			case DEFLECT_MAGE:
				return type == CombatType.MAGIC;
			case RANGE_MAGE:
				return !type.isMelee();
			case RANGE_MELEE:
				return type != CombatType.MAGIC;
			case MAGE_MELEE:
				return type != CombatType.RANGED;
			case RANGE_MAGE_MELEE:
				return true;
			default:
				return false;
		}
	}
}
