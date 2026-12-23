package com.runeparser.calc;

import java.util.Collections;
import java.util.List;
import java.util.Locale;
import lombok.Builder;
import lombok.Value;

/**
 * Everything about the player that the damage formulas need, frozen at the moment of an attack.
 *
 * Prayer values are whole percentages (100 = no prayer, 123 = +23%), so the formulas can use
 * integer maths and floor exactly like the game does.
 */
@Value
@Builder(toBuilder = true)
public class Loadout
{
	/* Boosted (visible) levels */
	int attackLevel;
	int strengthLevel;
	int rangedLevel;
	int magicLevel;

	/* Prayer multipliers in percent */
	@Builder.Default
	int meleeAttackPrayer = 100;
	@Builder.Default
	int meleeStrengthPrayer = 100;
	@Builder.Default
	int rangedAttackPrayer = 100;
	@Builder.Default
	int rangedStrengthPrayer = 100;
	@Builder.Default
	int magicAttackPrayer = 100;
	/** Extra magic damage from prayer, in percent (Augury = 4). */
	int magicDamagePrayer;

	/* Equipment totals, ammo slot ranged stats excluded */
	int stabBonus;
	int slashBonus;
	int crushBonus;
	int magicBonus;
	int rangedBonus;
	int strengthBonus;
	int rangedStrengthBonus;
	double magicDamagePercent;

	/* Ranged stats of the ammo the weapon fires, from the ammo slot or a quiver; none for other weapons */
	int ammoRangedBonus;
	int ammoRangedStrengthBonus;

	/** Null when the weapon type varbit has a value we don't know. */
	WeaponCategory weaponCategory;
	int styleIndex;

	/** Display name of the weapon, e.g. "Twisted bow". */
	String weaponName;

	/** Ticks between attacks with the current weapon and style (rapid already applied). */
	int attackSpeed;

	/** Normalized names of every worn item, but only the ammo that's fired, see {@link #normalize(String)}. */
	@Builder.Default
	List<String> gear = Collections.emptyList();

	/** Display names of every worn item and the ammo in a quiver. */
	@Builder.Default
	List<String> gearNames = Collections.emptyList();

	/** Names of the active offensive prayers, for display. */
	@Builder.Default
	List<String> prayers = Collections.emptyList();

	public CombatStyle getStyle()
	{
		return weaponCategory == null ? null : weaponCategory.styleAt(styleIndex);
	}

	public String getWeaponKey()
	{
		return normalize(weaponName);
	}

	/** Weapons that hit several monsters at once, whose XP is for all of them together. */
	public boolean hitsManyTargets()
	{
		return weaponContains("chinchompa", "venatorbow", "scythe", "bulwark");
	}

	public boolean weaponStartsWith(String... prefixes)
	{
		String key = getWeaponKey();
		for (String prefix : prefixes)
		{
			if (key.startsWith(prefix))
			{
				return true;
			}
		}
		return false;
	}

	public boolean weaponContains(String... parts)
	{
		String key = getWeaponKey();
		for (String part : parts)
		{
			if (key.contains(part))
			{
				return true;
			}
		}
		return false;
	}

	public boolean wearsStartingWith(String... prefixes)
	{
		for (String item : gear)
		{
			for (String prefix : prefixes)
			{
				if (item.startsWith(prefix))
				{
					return true;
				}
			}
		}
		return false;
	}

	public boolean wearsExactly(String normalizedName)
	{
		return gear.contains(normalizedName);
	}

	/**
	 * Lower-cases a name and removes spaces, so "Salve amulet (e)" and "Salve amulet(ei)"
	 * become "salveamulet(e)" and "salveamulet(ei)".
	 */
	public static String normalize(String name)
	{
		return name == null ? "" : name.toLowerCase(Locale.ROOT).replace(" ", "");
	}
}
