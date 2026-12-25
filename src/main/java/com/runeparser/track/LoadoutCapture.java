package com.runeparser.track;

import com.runeparser.calc.CombatStyle;
import com.runeparser.calc.Loadout;
import com.runeparser.calc.Stance;
import com.runeparser.calc.WeaponCategory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.IntFunction;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Client;
import net.runelite.api.EnumComposition;
import net.runelite.api.EnumID;
import net.runelite.api.EquipmentInventorySlot;
import net.runelite.api.Item;
import net.runelite.api.ItemContainer;
import net.runelite.api.ParamID;
import net.runelite.api.Prayer;
import net.runelite.api.Skill;
import net.runelite.api.StructComposition;
import net.runelite.api.gameval.InventoryID;
import net.runelite.api.gameval.VarPlayerID;
import net.runelite.api.gameval.VarbitID;
import net.runelite.client.game.ItemEquipmentStats;
import net.runelite.client.game.ItemStats;
import net.runelite.client.util.Text;

/**
 * Reads the player's levels, prayers, equipment and combat style from the client.
 * Must be called on the client thread.
 */
@Slf4j
public class LoadoutCapture
{
	private static final Prayer[] OFFENSIVE_PRAYERS = {
		Prayer.CLARITY_OF_THOUGHT, Prayer.IMPROVED_REFLEXES, Prayer.INCREDIBLE_REFLEXES,
		Prayer.BURST_OF_STRENGTH, Prayer.SUPERHUMAN_STRENGTH, Prayer.ULTIMATE_STRENGTH,
		Prayer.CHIVALRY, Prayer.PIETY, Prayer.ZEAL,
		Prayer.SHARP_EYE, Prayer.HAWK_EYE, Prayer.EAGLE_EYE, Prayer.DEADEYE, Prayer.RIGOUR,
		Prayer.MYSTIC_WILL, Prayer.MYSTIC_LORE, Prayer.MYSTIC_MIGHT, Prayer.MYSTIC_VIGOUR, Prayer.AUGURY,
	};

	private final Client client;
	private final IntFunction<ItemStats> itemStats;
	private final ItemNames itemNames;

	/** @param itemStats an item's bonuses by its id, null for what has none */
	public LoadoutCapture(Client client, IntFunction<ItemStats> itemStats, ItemNames itemNames)
	{
		this.client = client;
		this.itemStats = itemStats;
		this.itemNames = itemNames;
	}

	public Loadout capture()
	{
		Loadout.LoadoutBuilder builder = Loadout.builder()
			.attackLevel(client.getBoostedSkillLevel(Skill.ATTACK))
			.strengthLevel(client.getBoostedSkillLevel(Skill.STRENGTH))
			.rangedLevel(client.getBoostedSkillLevel(Skill.RANGED))
			.magicLevel(client.getBoostedSkillLevel(Skill.MAGIC));

		applyPrayers(builder);
		int categoryId = client.getVarbitValue(VarbitID.COMBAT_WEAPON_CATEGORY);
		WeaponCategory category = WeaponCategory.fromVarbit(categoryId);
		int styleIndex = client.getVarpValue(VarPlayerID.COM_MODE);
		if (styleIndex == 4)
		{
			styleIndex += client.getVarbitValue(VarbitID.AUTOCAST_DEFMODE);
		}
		String[] gameStyles = category == null ? null : gameStyles(categoryId);
		if (gameStyles != null && !category.agreesWith(gameStyles))
		{
			// The game renumbered or changed this kind of weapon: better no numbers than wrong ones
			log.debug("Weapon category {} has the styles {} in the game, which isn't a {}", categoryId, Arrays.toString(gameStyles), category);
			category = null;
		}
		int weaponSpeed = applyEquipment(builder, category);
		builder.weaponCategory(category).styleIndex(styleIndex);

		CombatStyle style = category == null ? null : category.styleAt(styleIndex);
		int speed = weaponSpeed > 0 ? weaponSpeed : 4;
		if (style != null && style.getStance() == Stance.RAPID)
		{
			speed--;
		}
		return builder.attackSpeed(speed).build();
	}

	/** The game's names for the styles of a weapon's buttons, null for a button there isn't; null when it has none. */
	private String[] gameStyles(int categoryId)
	{
		EnumComposition categories = client.getEnum(EnumID.WEAPON_STYLES);
		int stylesId = categories == null ? -1 : categories.getIntValue(categoryId);
		EnumComposition styles = stylesId == -1 ? null : client.getEnum(stylesId);
		int[] structs = styles == null ? null : styles.getIntVals();
		if (structs == null)
		{
			return null;
		}
		String[] names = new String[structs.length];
		for (int i = 0; i < structs.length; i++)
		{
			StructComposition struct = client.getStructComposition(structs[i]);
			String name = struct == null ? null : struct.getStringValue(ParamID.ATTACK_STYLE_NAME);
			names[i] = name == null || name.isEmpty() || "Other".equalsIgnoreCase(name) ? null : name;
		}
		return names;
	}


	/**
	 * @return the weapon's attack speed in ticks, or 0 if unknown
	 */
	private int applyEquipment(Loadout.LoadoutBuilder builder, WeaponCategory category)
	{
		int stab = 0, slash = 0, crush = 0, magic = 0, ranged = 0, strength = 0, rangedStrength = 0;
		int ammoRanged = 0, ammoRangedStrength = 0, weaponSpeed = 0, capeId = -1;
		double magicDamage = 0;
		String weaponName = "Unarmed";
		List<String> gear = new ArrayList<>();
		List<String> gearNames = new ArrayList<>();
		// The ammo slot first: the game prefers what's in it when both slots have something the weapon fires
		List<Integer> ammo = new ArrayList<>();

		ItemContainer equipment = client.getItemContainer(InventoryID.WORN);
		if (equipment != null)
		{
			for (EquipmentInventorySlot slot : EquipmentInventorySlot.values())
			{
				Item item = equipment.getItem(slot.getSlotIdx());
				if (item == null || item.getId() < 0)
				{
					continue;
				}

				String name = itemNames.name(item.getId());
				gearNames.add(name);
				if (slot == EquipmentInventorySlot.AMMO)
				{
					ammo.add(item.getId());
					continue;
				}
				gear.add(Loadout.normalize(name));
				if (slot == EquipmentInventorySlot.WEAPON)
				{
					weaponName = name;
				}
				if (slot == EquipmentInventorySlot.CAPE)
				{
					capeId = item.getId();
				}

				ItemEquipmentStats e = bonuses(item.getId());
				if (e == null)
				{
					continue;
				}
				stab += e.getAstab();
				slash += e.getAslash();
				crush += e.getAcrush();
				magic += e.getAmagic();
				strength += e.getStr();
				magicDamage += e.getMdmg();
				ranged += e.getArange();
				rangedStrength += e.getRstr();
				if (slot == EquipmentInventorySlot.WEAPON)
				{
					weaponSpeed = e.getAspeed();
				}
			}
		}

		Item inQuiver = capeId >= 0 && itemNames.isQuiver(capeId) ? Ammo.inQuiver(client) : null;
		if (inQuiver != null)
		{
			ammo.add(inQuiver.getId());
			gearNames.add(itemNames.name(inQuiver.getId()));
		}
		for (int id : ammo)
		{
			String name = itemNames.name(id);
			if (!Ammo.fires(category, weaponName, name))
			{
				continue;
			}
			gear.add(Loadout.normalize(name));
			ItemEquipmentStats e = bonuses(id);
			if (e != null)
			{
				ammoRanged = e.getArange();
				ammoRangedStrength = e.getRstr();
			}
			if (Ammo.isImproved(capeId, name))
			{
				ammoRanged += Ammo.CHARGED_QUIVER_RANGED;
				ammoRangedStrength += Ammo.CHARGED_QUIVER_STRENGTH;
			}
			break;
		}

		builder.stabBonus(stab)
			.slashBonus(slash)
			.crushBonus(crush)
			.magicBonus(magic)
			.rangedBonus(ranged)
			.strengthBonus(strength)
			.rangedStrengthBonus(rangedStrength)
			.magicDamagePercent(magicDamage)
			.ammoRangedBonus(ammoRanged)
			.ammoRangedStrengthBonus(ammoRangedStrength)
			.weaponName(weaponName)
			.gear(gear)
			.gearNames(gearNames);
		return weaponSpeed;
	}

	private ItemEquipmentStats bonuses(int itemId)
	{
		ItemStats stats = itemStats.apply(itemId);
		return stats == null ? null : stats.getEquipment();
	}

	private void applyPrayers(Loadout.LoadoutBuilder builder)
	{
		int meleeAttack = 100, meleeStrength = 100, rangedAttack = 100, rangedStrength = 100;
		int magicAttack = 100, magicDamage = 0;
		List<String> active = new ArrayList<>();

		for (Prayer prayer : OFFENSIVE_PRAYERS)
		{
			if (client.getVarbitValue(prayer.getVarbit()) != 1)
			{
				continue;
			}
			active.add(Text.titleCase(prayer));
			switch (prayer)
			{
				case CLARITY_OF_THOUGHT:
					meleeAttack = Math.max(meleeAttack, 105);
					break;
				case IMPROVED_REFLEXES:
					meleeAttack = Math.max(meleeAttack, 110);
					break;
				case INCREDIBLE_REFLEXES:
					meleeAttack = Math.max(meleeAttack, 115);
					break;
				case BURST_OF_STRENGTH:
					meleeStrength = Math.max(meleeStrength, 105);
					break;
				case SUPERHUMAN_STRENGTH:
					meleeStrength = Math.max(meleeStrength, 110);
					break;
				case ULTIMATE_STRENGTH:
					meleeStrength = Math.max(meleeStrength, 115);
					break;
				case CHIVALRY:
					meleeAttack = Math.max(meleeAttack, 115);
					meleeStrength = Math.max(meleeStrength, 118);
					break;
				case PIETY:
					meleeAttack = Math.max(meleeAttack, 120);
					meleeStrength = Math.max(meleeStrength, 123);
					break;
				case ZEAL:
					meleeAttack = Math.max(meleeAttack, 125);
					meleeStrength = Math.max(meleeStrength, 128);
					break;
				case SHARP_EYE:
					rangedAttack = Math.max(rangedAttack, 105);
					rangedStrength = Math.max(rangedStrength, 105);
					break;
				case HAWK_EYE:
					rangedAttack = Math.max(rangedAttack, 110);
					rangedStrength = Math.max(rangedStrength, 110);
					break;
				case EAGLE_EYE:
					rangedAttack = Math.max(rangedAttack, 115);
					rangedStrength = Math.max(rangedStrength, 115);
					break;
				case DEADEYE:
					rangedAttack = Math.max(rangedAttack, 118);
					rangedStrength = Math.max(rangedStrength, 118);
					break;
				case RIGOUR:
					rangedAttack = Math.max(rangedAttack, 120);
					rangedStrength = Math.max(rangedStrength, 123);
					break;
				case MYSTIC_WILL:
					magicAttack = Math.max(magicAttack, 105);
					break;
				case MYSTIC_LORE:
					magicAttack = Math.max(magicAttack, 110);
					magicDamage = Math.max(magicDamage, 1);
					break;
				case MYSTIC_MIGHT:
					magicAttack = Math.max(magicAttack, 115);
					magicDamage = Math.max(magicDamage, 2);
					break;
				case MYSTIC_VIGOUR:
					magicAttack = Math.max(magicAttack, 118);
					magicDamage = Math.max(magicDamage, 3);
					break;
				case AUGURY:
					magicAttack = Math.max(magicAttack, 125);
					magicDamage = Math.max(magicDamage, 4);
					break;
				default:
					break;
			}
		}

		builder.meleeAttackPrayer(meleeAttack)
			.meleeStrengthPrayer(meleeStrength)
			.rangedAttackPrayer(rangedAttack)
			.rangedStrengthPrayer(rangedStrength)
			.magicAttackPrayer(magicAttack)
			.magicDamagePrayer(magicDamage)
			.prayers(active);
	}
}
