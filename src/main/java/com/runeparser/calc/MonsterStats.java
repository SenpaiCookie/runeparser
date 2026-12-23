package com.runeparser.calc;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import lombok.Data;

/**
 * Defensive stats of one form of a boss, as listed on the OSRS Wiki. Generated into monsters.json
 * by tools/build_boss_table.py.
 */
@Data
public class MonsterStats
{
	/** The NPC's name, e.g. "Dusk". */
	private String name;
	/** The fight it belongs to when that differs from the NPC name, e.g. "Grotesque Guardians". */
	private String boss;
	/** Form or phase, e.g. "Magma" or "Phase 2"; null if the boss has one form. */
	private String variant;
	/** Difficulty the kill is ranked in, e.g. "Awakened" or "Hard mode"; null if there's only one. */
	private String mode;
	private String category;
	/** How the boss's stats or damage taken change during or between fights; null if they don't. */
	private String scaling;
	/** False when luck can't be worked out (raids, damage reduction we can't see). */
	private Boolean luck;
	/**
	 * False when not even the damage per attack can be worked out: defence, armour or damage taken
	 * change in ways the table doesn't hold (CoX, ToA, damage reduction). Hitpoints that scale with the
	 * party don't matter here.
	 */
	private Boolean dps;
	/**
	 * False for a phase that "dies" before the fight is over, like the Wardens' Obelisk: its death
	 * doesn't end the kill. Null means it does.
	 */
	private Boolean endsFight;
	/** Combat XP bonus in percent (Scurrius solo: 20), from the OSRS Wiki; null when unknown. */
	private Double xpBonus;
	private int[] ids;
	private int size;
	private int hitpoints;
	private int defenceLevel;
	/** For bosses whose defence falls as they lose hitpoints (Vardorvis); null otherwise. */
	private Integer defenceLevelAtZeroHp;
	/**
	 * The form whose lost hitpoints decide this one's defence, each time it changes form (the Archive Guardian's
	 * goes by what it lost on the ground). Null when its own do. What special attacks took off isn't added to
	 * that: the lower of the two counts.
	 */
	private String defenceFollows;
	/** True for a phase that starts with its full stats: what special attacks took off before is gone. */
	private Boolean freshStats;
	/** What the boss says when this phase starts, for one that keeps the NPC id of the phase before it. */
	private String shout;
	/** Special attacks can't lower its defence below this; null when there's no limit. */
	private Integer minDefence;
	/** The level it defends against magic with, for the few where that isn't its Magic level. */
	private Integer magicDefenceLevel;
	/** Its magic attack bonus where that's above its Magic level (the twisted bow uses the higher); else null. */
	private Integer magicAttackBonus;
	/** Taken off every melee and ranged hit; negative when it adds damage. Null when it has none. */
	private Integer flatArmour;
	/** Its armour grows as this other NPC of the fight loses hitpoints: Bork's with the Smorks'. */
	private String armourGrowsWith;
	/** Why attacks on this form do nothing ("invulnerable while charging"); null for most. */
	private String immune;
	private int magicLevel;
	private int dstab;
	private int dslash;
	private int dcrush;
	private int dmagic;
	private int dlight;
	private int dstandard;
	private int dheavy;
	private List<String> attributes = new ArrayList<>();

	/** The name fights and rankings are grouped by. */
	public String getEncounter()
	{
		return boss != null ? boss : name;
	}

	public boolean isLuckSupported()
	{
		return luck == null || luck;
	}

	public boolean isDpsSupported()
	{
		return dps == null || dps;
	}

	/** Tombs of Amascut monsters, whose defence rolls scale with the raid level. */
	public boolean isTombsOfAmascut()
	{
		return "Tombs of Amascut".equals(category);
	}

	public boolean startsWithFreshStats()
	{
		return freshStats != null && freshStats;
	}

	/** Whether this form dying ends the fight. */
	public boolean endsFightOnDeath()
	{
		return endsFight == null || endsFight;
	}

	/** Why luck isn't judged against this boss, or null when it is. */
	public String noLuckReason()
	{
		if (isLuckSupported())
		{
			return null;
		}
		return getEncounter() + ": " + (scaling != null ? scaling : "luck isn't worked out in raids");
	}

	public boolean hasAttribute(String attribute)
	{
		if (attributes == null)
		{
			return false;
		}
		for (String a : attributes)
		{
			if (a.toLowerCase(Locale.ROOT).equals(attribute))
			{
				return true;
			}
		}
		return false;
	}

	/**
	 * @param hpFraction remaining hitpoints between 0 and 1
	 */
	public int defenceLevelAt(double hpFraction)
	{
		if (defenceLevelAtZeroHp == null)
		{
			return defenceLevel;
		}
		double f = Math.max(0, Math.min(1, hpFraction));
		return defenceLevelAtZeroHp + (int) Math.floor((defenceLevel - defenceLevelAtZeroHp) * f);
	}

	/** Its defence level after what the player's special attacks took off, never below its lowest. */
	public int defenceLevelAt(double hpFraction, DefenceDrain drain)
	{
		int level = defenceLevelAt(hpFraction);
		if (defenceFollows != null)
		{
			return Math.min(level, Math.max(minDefence == null ? 0 : minDefence, defenceLevel - drain.getDefence()));
		}
		// Where defence falls with hitpoints it can be below the limit without any help
		int lowest = minDefence == null ? 0 : Math.min(minDefence, level);
		return Math.max(lowest, level - drain.getDefence());
	}

	/** The level it defends against magic with, after what the player's special attacks took off. */
	public int magicDefenceLevel(DefenceDrain drain)
	{
		return magicDefenceLevel != null ? Math.max(0, magicDefenceLevel - drain.getDefence())
			: Math.max(0, magicLevel - drain.getMagic());
	}

	/** What the twisted bow's strength depends on. */
	public int twistedBowMagic(DefenceDrain drain)
	{
		int level = Math.max(0, magicLevel - drain.getMagic());
		int magic = magicAttackBonus == null ? level : Math.max(level, magicAttackBonus);
		return Math.min(hasAttribute("xerician") ? 350 : 250, magic);
	}

	public int defenceBonus(CombatType type, RangedDefenceType rangedType)
	{
		switch (type)
		{
			case STAB:
				return dstab;
			case SLASH:
				return dslash;
			case CRUSH:
				return dcrush;
			case MAGIC:
				return dmagic;
			case RANGED:
				if (rangedType == RangedDefenceType.LIGHT)
				{
					return dlight;
				}
				if (rangedType == RangedDefenceType.HEAVY)
				{
					return dheavy;
				}
				return dstandard;
			default:
				throw new IllegalArgumentException(type.name());
		}
	}
}
