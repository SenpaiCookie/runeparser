package com.runeparser.calc;

import static com.runeparser.calc.CombatType.CRUSH;
import static com.runeparser.calc.CombatType.MAGIC;
import static com.runeparser.calc.CombatType.RANGED;
import static com.runeparser.calc.CombatType.SLASH;
import static com.runeparser.calc.CombatType.STAB;
import static com.runeparser.calc.Stance.ACCURATE;
import static com.runeparser.calc.Stance.AGGRESSIVE;
import static com.runeparser.calc.Stance.CASTING;
import static com.runeparser.calc.Stance.CONTROLLED;
import static com.runeparser.calc.Stance.DEFENSIVE;
import static com.runeparser.calc.Stance.DEFENSIVE_CASTING;
import static com.runeparser.calc.Stance.LONGRANGE;
import static com.runeparser.calc.Stance.RAPID;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Weapon categories keyed by the value of the {@code VarbitID.COMBAT_WEAPON_CATEGORY} varbit, with
 * the combat style behind each style index of the {@code VarPlayerID.COM_MODE} varp.
 *
 * Index 0-3 are the four buttons (top-left, top-right, bottom-left, bottom-right); 4 is
 * autocast and 5 is defensive autocast.
 *
 * The game's own data (EnumID.WEAPON_STYLES) has each button's stance but not whether it stabs or
 * slashes, so the attack types are listed here, from the OSRS Wiki. LoadoutCapture checks a category
 * against the game's data before using it. Categories not listed here count as unsupported.
 */
public enum WeaponCategory
{
	UNARMED(0, null, s(CRUSH, ACCURATE), s(CRUSH, AGGRESSIVE), null, s(CRUSH, DEFENSIVE)),
	AXE(1, null, s(SLASH, ACCURATE), s(SLASH, AGGRESSIVE), s(CRUSH, AGGRESSIVE), s(SLASH, DEFENSIVE)),
	BLUNT(2, null, s(CRUSH, ACCURATE), s(CRUSH, AGGRESSIVE), null, s(CRUSH, DEFENSIVE)),
	BOW(3, RangedDefenceType.STANDARD, s(RANGED, ACCURATE), s(RANGED, RAPID), null, s(RANGED, LONGRANGE)),
	CLAW(4, null, s(SLASH, ACCURATE), s(SLASH, AGGRESSIVE), s(STAB, CONTROLLED), s(SLASH, DEFENSIVE)),
	CROSSBOW(5, RangedDefenceType.HEAVY, s(RANGED, ACCURATE), s(RANGED, RAPID), null, s(RANGED, LONGRANGE)),
	SLASH_SWORD(9, null, s(SLASH, ACCURATE), s(SLASH, AGGRESSIVE), s(STAB, CONTROLLED), s(SLASH, DEFENSIVE)),
	TWO_HANDED_SWORD(10, null, s(SLASH, ACCURATE), s(SLASH, AGGRESSIVE), s(CRUSH, AGGRESSIVE), s(SLASH, DEFENSIVE)),
	PICKAXE(11, null, s(STAB, ACCURATE), s(STAB, AGGRESSIVE), s(CRUSH, AGGRESSIVE), s(STAB, DEFENSIVE)),
	POLEARM(12, null, s(STAB, CONTROLLED), s(SLASH, AGGRESSIVE), null, s(STAB, DEFENSIVE)),
	POLESTAFF(13, null, s(CRUSH, ACCURATE), s(CRUSH, AGGRESSIVE), null, s(CRUSH, DEFENSIVE)),
	SCYTHE(14, null, s(SLASH, ACCURATE), s(SLASH, AGGRESSIVE), s(CRUSH, AGGRESSIVE), s(SLASH, DEFENSIVE)),
	SPEAR(15, null, s(STAB, CONTROLLED), s(SLASH, CONTROLLED), s(CRUSH, CONTROLLED), s(STAB, DEFENSIVE)),
	SPIKED(16, null, s(CRUSH, ACCURATE), s(CRUSH, AGGRESSIVE), s(STAB, CONTROLLED), s(CRUSH, DEFENSIVE)),
	STAB_SWORD(17, null, s(STAB, ACCURATE), s(STAB, AGGRESSIVE), s(SLASH, AGGRESSIVE), s(STAB, DEFENSIVE)),
	STAFF(18, null, s(CRUSH, ACCURATE), s(CRUSH, AGGRESSIVE), null, s(CRUSH, DEFENSIVE), s(MAGIC, CASTING), s(MAGIC, DEFENSIVE_CASTING)),
	THROWN(19, RangedDefenceType.LIGHT, s(RANGED, ACCURATE), s(RANGED, RAPID), null, s(RANGED, LONGRANGE)),
	WHIP(20, null, s(SLASH, ACCURATE), s(SLASH, CONTROLLED), null, s(SLASH, DEFENSIVE)),
	BLADED_STAFF(21, null, s(STAB, ACCURATE), s(SLASH, AGGRESSIVE), null, s(CRUSH, DEFENSIVE), s(MAGIC, CASTING), s(MAGIC, DEFENSIVE_CASTING)),
	/** Tridents, the Sanguinesti staff and Tumeken's shadow. */
	POWERED_STAFF(24, null, s(MAGIC, ACCURATE), s(MAGIC, ACCURATE), null, s(MAGIC, LONGRANGE)),
	BANNER(25, null, s(STAB, ACCURATE), s(SLASH, AGGRESSIVE), s(CRUSH, CONTROLLED), s(STAB, DEFENSIVE)),
	BLUDGEON(27, null, s(CRUSH, AGGRESSIVE), s(CRUSH, AGGRESSIVE), null, s(CRUSH, AGGRESSIVE)),
	BULWARK(28, null, s(CRUSH, ACCURATE), null, null, null),
	PARTISAN(30, null, s(STAB, ACCURATE), s(STAB, AGGRESSIVE), s(CRUSH, AGGRESSIVE), s(STAB, DEFENSIVE));

	private static final Map<Integer, WeaponCategory> BY_ID = new HashMap<>();

	static
	{
		for (WeaponCategory category : values())
		{
			BY_ID.put(category.id, category);
		}
		// The game has two more kinds with the same buttons
		BY_ID.put(29, POWERED_STAFF);
		BY_ID.put(37, POWERED_STAFF);
	}

	private final int id;
	private final RangedDefenceType rangedDefenceType;
	private final CombatStyle[] styles;

	WeaponCategory(int id, RangedDefenceType rangedDefenceType, CombatStyle... styles)
	{
		this.id = id;
		this.rangedDefenceType = rangedDefenceType;
		this.styles = styles;
	}

	private static CombatStyle s(CombatType type, Stance stance)
	{
		return CombatStyle.of(type, stance);
	}

	public static WeaponCategory fromVarbit(int value)
	{
		return BY_ID.get(value);
	}

	/**
	 * @return the ranged defence the target uses against this weapon, or null for non-ranged weapons
	 */
	public RangedDefenceType getRangedDefenceType()
	{
		return rangedDefenceType;
	}

	/**
	 * Whether this is the category the game means: its names for the styles of all the buttons ("Accurate", "Ranging",
	 * "Casting"), null for a button there isn't, have to go with what we have. Looking at just the button in use isn't
	 * enough, as "Defensive" is on nearly everything.
	 */
	public boolean agreesWith(String[] gameStyles)
	{
		for (int index = 0; index < Math.max(gameStyles.length, styles.length); index++)
		{
			CombatStyle style = styleAt(index);
			String name = index < gameStyles.length ? gameStyles[index] : null;
			if (style == null ? name != null : name == null || !agrees(style, name.toLowerCase(Locale.ROOT)))
			{
				return false;
			}
		}
		return true;
	}

	private static boolean agrees(CombatStyle style, String name)
	{
		CombatType type = style.getType();
		switch (name)
		{
			case "accurate":
				return type.isMelee() && style.getStance() == ACCURATE;
			case "aggressive":
				return type.isMelee() && style.getStance() == AGGRESSIVE;
			case "controlled":
				return type.isMelee() && style.getStance() == CONTROLLED;
			case "defensive":
				return type.isMelee() ? style.getStance() == DEFENSIVE : type == MAGIC;
			case "casting":
				return type == MAGIC;
			case "ranging":
			case "longrange":
				return type == RANGED;
			default:
				return false;
		}
	}

	public CombatStyle styleAt(int index)
	{
		if (index < 0 || index >= styles.length)
		{
			return null;
		}
		return styles[index];
	}
}
