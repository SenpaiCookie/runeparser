package com.runeparser.track;

import com.google.common.collect.ImmutableSet;
import com.runeparser.calc.Loadout;
import com.runeparser.calc.WeaponCategory;
import java.util.Set;
import net.runelite.api.Client;
import net.runelite.api.Item;
import net.runelite.api.gameval.ItemID;
import net.runelite.api.gameval.VarPlayerID;

/**
 * Which ammo a weapon fires. Dizana's quiver has an ammo slot of its own, so there can be arrows in one
 * slot and bolts in the other, or a blessing in one of them. Only what's fired adds to the damage.
 */
final class Ammo
{
	/** Bows that make their own arrows; what's in the ammo slots does nothing for them. */
	private static final String[] WITHOUT_AMMO = {
		"crystalbow", "corruptedbow", "bowoffaerdhinen", "craw'sbow", "webweaverbow", "starterbow",
	};
	/** Quivers with charges: arrows and bolts fired from either slot get better. */
	private static final Set<Integer> CHARGED_QUIVERS = ImmutableSet.of(
		ItemID.DIZANAS_QUIVER_CHARGED, ItemID.DIZANAS_QUIVER_CHARGED_TROUVER,
		ItemID.DIZANAS_QUIVER_INFINITE, ItemID.DIZANAS_QUIVER_INFINITE_TROUVER,
		ItemID.SKILLCAPE_MAX_DIZANAS, ItemID.SKILLCAPE_MAX_DIZANAS_TROUVER);
	static final int CHARGED_QUIVER_RANGED = 10;
	static final int CHARGED_QUIVER_STRENGTH = 1;

	private Ammo()
	{
	}

	/** What's in the quiver; null when it's empty. Only means something while the player has a quiver. */
	static Item inQuiver(Client client)
	{
		int id = client.getVarpValue(VarPlayerID.DIZANAS_QUIVER_TEMP_AMMO);
		int amount = client.getVarpValue(VarPlayerID.DIZANAS_QUIVER_TEMP_AMMO_AMOUNT);
		return id > 0 && amount > 0 ? new Item(id, amount) : null;
	}

	/** Whether a weapon fires this ammo, by their names. */
	static boolean fires(WeaponCategory category, String weapon, String ammo)
	{
		String bow = Loadout.normalize(weapon), name = Loadout.normalize(ammo);
		if (category == WeaponCategory.CROSSBOW)
		{
			// Ascension bolts only fit their own crossbows, which fire nothing else
			return bow.contains("ballista") ? name.contains("javelin")
				: name.contains("bolt") && name.contains("ascension") == bow.startsWith("ascensioncrossbow");
		}
		if (category != WeaponCategory.BOW)
		{
			return false;
		}
		for (String without : WITHOUT_AMMO)
		{
			if (bow.startsWith(without))
			{
				return false;
			}
		}
		return name.contains("arrow");
	}

	/** Whether a cape makes this ammo better, on top of its own bonuses. A quiver only takes arrows and bolts. */
	static boolean isImproved(int capeId, String ammo)
	{
		return CHARGED_QUIVERS.contains(capeId) && !Loadout.normalize(ammo).contains("javelin");
	}
}
