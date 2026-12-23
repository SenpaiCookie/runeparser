package com.runeparser.calc;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Turns a {@link Loadout} and a target into the expected damage distribution of one attack,
 * following the OSRS Wiki's DPS formulas (integer maths, floors in the same places).
 *
 * Effects we know exist but don't model yet make the attack "unsupported" instead of
 * silently giving a wrong answer; unsupported attacks are left out of the luck numbers.
 */
public final class DamageCalculator
{
	/** Weapons whose special passive changes damage in ways not modelled yet. */
	private static final String[] UNMODELLED_WEAPONS = {
		"soulreaperaxe", "dualmacuahuitl", "venatorbow", "colossalblade", "keris", "arclight", "emberlight",
		"darklight", "silverlight", "tonalztics", "eclipseatlatl", "dragonhunterwand", "chinchompa",
		"ahrim's", "dharok's", "karil's", "verac's", "guthan's", "blisterwood", "ivandis",
		"abyssalbludgeon",
	};
	/** Weapons that split every attack into two hits. */
	private static final String[] TWO_HIT_WEAPONS = {
		"torag'shammers", "sulphurblades", "glacialtemotli", "earthboundtecpatl",
	};
	/** Half as much accuracy and damage again in the Wilderness while they're charged. */
	private static final String[] REVENANT_WEAPONS = {
		"ursinechainmace", "viggora'schainmace", "craw'sbow", "webweaverbow", "accursedsceptre", "thammaron'ssceptre",
	};
	private static final String[] RAT_BONE_WEAPONS = {"bonemace", "boneshortbow"};
	private static final String[] DEMONBANE_WEAPONS = {"scorchingbow", "burningclaws", "boneclaws"};

	private DamageCalculator()
	{
	}

	/**
	 * @param hpFraction the target's remaining hitpoints between 0 and 1, for bosses whose defence falls
	 *                   with them (and for Ruby bolts when the options don't say what it has left)
	 */
	public static AttackModel compute(Loadout loadout, MonsterStats target, double hpFraction, CalcOptions options)
	{
		CombatStyle style = loadout.getStyle();
		if (style == null)
		{
			return AttackModel.unsupported("unknown weapon type or attack style", null);
		}
		if (target.getImmune() != null)
		{
			return AttackModel.unsupported(target.getEncounter() + ": " + target.getImmune(), style);
		}
		if (!target.isDpsSupported())
		{
			return AttackModel.unsupported(target.getEncounter() + ": "
				+ (target.getScaling() != null ? target.getScaling() : "stats change during the fight"), style);
		}

		String unmodelled = unmodelledEffect(loadout, style, target);
		if (unmodelled != null)
		{
			return AttackModel.unsupported(unmodelled, style);
		}

		AttackModel model;
		switch (style.getType())
		{
			case MAGIC:
				model = magic(loadout, target, style, options);
				break;
			case RANGED:
				model = ranged(loadout, target, style, hpFraction, options);
				break;
			default:
				model = melee(loadout, target, style, hpFraction, options);
		}
		return model.isSupported() ? afterTarget(model, target, style.getType(), options) : model;
	}

	/** What the target itself makes of the damage: limits, resistances and flat armour. */
	private static AttackModel afterTarget(AttackModel model, MonsterStats target, CombatType type, CalcOptions options)
	{
		Integer flatArmour = options.getFlatArmour() != null ? options.getFlatArmour() : target.getFlatArmour();
		List<HitRoll> rolls = new ArrayList<>();
		int maxHit = 0;
		for (HitRoll roll : model.getRolls())
		{
			HitRoll taken = roll;
			if ("Zulrah".equals(target.getName()))
			{
				taken = taken.rerollingAbove(50, 45, 50);
			}
			else if ("Kraken".equals(target.getName()) && type == CombatType.RANGED)
			{
				taken = taken.dividedBy(7);
			}
			else if ("Verzik Vitur".equals(target.getName()) && target.getVariant() != null && target.getVariant().endsWith("phase 1"))
			{
				taken = taken.limitedTo(type.isMelee() ? 10 : 3);
			}
			if (type != CombatType.MAGIC && flatArmour != null)
			{
				taken = taken.withFlatArmour(flatArmour);
			}
			rolls.add(taken);
			maxHit = Math.max(maxHit, taken.getMaxHit());
		}
		return new AttackModel(rolls, model.getStyle(), null, model.getAttackRoll(), model.getDefenceRoll(), maxHit);
	}

	private static AttackModel melee(Loadout l, MonsterStats target, CombatStyle style, double hpFraction, CalcOptions options)
	{
		Stance stance = style.getStance();
		int effAttack = applyPercent(l.getAttackLevel(), l.getMeleeAttackPrayer())
			+ (stance == Stance.ACCURATE ? 3 : stance == Stance.CONTROLLED ? 1 : 0) + 8;
		int effStrength = applyPercent(l.getStrengthLevel(), l.getMeleeStrengthPrayer())
			+ (stance == Stance.AGGRESSIVE ? 3 : stance == Stance.CONTROLLED ? 1 : 0) + 8;

		if (hasVoid(l, "voidmeleehelm"))
		{
			effAttack = effAttack * 11 / 10;
			effStrength = effStrength * 11 / 10;
		}

		int attackRoll = effAttack * (meleeAttackBonus(l, style.getType()) + 64);
		int maxHit = (effStrength * (l.getStrengthBonus() + 64) + 320) / 640;

		Salve salve = salve(l);
		if (target.hasAttribute("undead") && salve != Salve.NONE)
		{
			if (salve == Salve.E || salve == Salve.EI)
			{
				attackRoll = attackRoll * 6 / 5;
				maxHit = maxHit * 6 / 5;
			}
			else
			{
				attackRoll = attackRoll * 7 / 6;
				maxHit = maxHit * 7 / 6;
			}
		}
		else if (options.isOnSlayerTask() && wearsSlayerHelm(l, false))
		{
			attackRoll = attackRoll * 7 / 6;
			maxHit = maxHit * 7 / 6;
		}

		if (target.hasAttribute("dragon") && l.weaponStartsWith("dragonhunterlance"))
		{
			attackRoll = attackRoll * 6 / 5;
			maxHit = maxHit * 6 / 5;
		}
		if (hasRevenantBonus(l, target))
		{
			attackRoll = attackRoll * 3 / 2;
			maxHit = maxHit * 3 / 2;
		}
		if (l.weaponStartsWith(RAT_BONE_WEAPONS))
		{
			maxHit += 10;
		}

		int defenceRoll = raidDefenceRoll(defenceRoll(target.defenceLevelAt(hpFraction, options.getDrain()),
			target.defenceBonus(style.getType(), null)), target, options);

		List<HitRoll> rolls = new ArrayList<>();
		if (style.getType() == CombatType.STAB && l.weaponStartsWith("osmumten'sfang"))
		{
			// Two accuracy rolls, damage between 15% and 85% of the max hit. In ToA the second roll is a
			// plain second chance (OSRS Wiki DPS calculator)
			int trim = maxHit * 3 / 20;
			double single = accuracy(attackRoll, defenceRoll);
			double fang = target.isTombsOfAmascut() ? 1 - (1 - single) * (1 - single) : fangAccuracy(attackRoll, defenceRoll);
			rolls.add(HitRoll.range(fang, trim, maxHit - trim));
		}
		else if (l.weaponContains("scytheofvitur") && !l.weaponContains("uncharged"))
		{
			// One hitsplat per extra tile of size, each with half the previous max hit
			double accuracy = accuracy(attackRoll, defenceRoll);
			int hits = target.getSize() >= 3 ? 3 : target.getSize() == 2 ? 2 : 1;
			int max = maxHit;
			for (int i = 0; i < hits; i++)
			{
				rolls.add(HitRoll.uniform(accuracy, max));
				max /= 2;
			}
		}
		else if (l.weaponStartsWith(TWO_HIT_WEAPONS))
		{
			double accuracy = accuracy(attackRoll, defenceRoll);
			rolls.add(HitRoll.uniform(accuracy, maxHit / 2));
			rolls.add(HitRoll.uniform(accuracy, maxHit - maxHit / 2));
		}
		else
		{
			rolls.add(HitRoll.uniform(accuracy(attackRoll, defenceRoll), maxHit));
		}

		return new AttackModel(rolls, style, null, attackRoll, defenceRoll, maxHit);
	}

	private static AttackModel ranged(Loadout l, MonsterStats target, CombatStyle style, double hpFraction, CalcOptions options)
	{
		WeaponCategory category = l.getWeaponCategory();
		int rangedBonus = l.getRangedBonus();
		int rangedStrength = l.getRangedStrengthBonus();
		if (category == WeaponCategory.BOW || category == WeaponCategory.CROSSBOW)
		{
			rangedBonus += l.getAmmoRangedBonus();
			rangedStrength += l.getAmmoRangedStrengthBonus();
		}
		if (l.weaponContains("blowpipe"))
		{
			rangedStrength += options.getBlowpipeDartStrength();
		}

		int stanceBonus = style.getStance() == Stance.ACCURATE ? 3 : 0;
		int effAttack = applyPercent(l.getRangedLevel(), l.getRangedAttackPrayer()) + stanceBonus + 8;
		int effStrength = applyPercent(l.getRangedLevel(), l.getRangedStrengthPrayer()) + stanceBonus + 8;

		if (hasVoid(l, "voidrangerhelm"))
		{
			effAttack = effAttack * 11 / 10;
			effStrength = hasEliteVoid(l) ? effStrength * 9 / 8 : effStrength * 11 / 10;
		}

		int attackRoll = effAttack * (rangedBonus + 64);
		int maxHit = (effStrength * (rangedStrength + 64) + 320) / 640;

		boolean dragonbane = target.hasAttribute("dragon") && l.weaponStartsWith("dragonhuntercrossbow");
		boolean revenant = hasRevenantBonus(l, target);
		// On a slayer task the bonuses on damage are added together, else they're multiplied
		boolean added = false;
		Salve salve = salve(l);
		boolean undead = target.hasAttribute("undead");
		if (undead && salve == Salve.EI)
		{
			attackRoll = attackRoll * 6 / 5;
			maxHit = maxHit * 6 / 5;
		}
		else if (undead && salve == Salve.I)
		{
			attackRoll = attackRoll * 7 / 6;
			maxHit = maxHit * 7 / 6;
		}
		else if (options.isOnSlayerTask() && wearsSlayerHelm(l, true))
		{
			attackRoll = attackRoll * 23 / 20;
			maxHit = maxHit * (23 + (revenant ? 10 : 0) + (dragonbane ? 5 : 0)) / 20;
			added = true;
		}

		if (l.weaponStartsWith("twistedbow"))
		{
			int magic = target.twistedBowMagic(options.getDrain());
			attackRoll = (int) ((long) attackRoll * twistedBowPercent(magic, true) / 100);
			maxHit = maxHit * twistedBowPercent(magic, false) / 100;
		}
		if (revenant)
		{
			attackRoll = attackRoll * 3 / 2;
			maxHit = added ? maxHit : maxHit * 3 / 2;
		}
		if (dragonbane)
		{
			attackRoll = attackRoll * 13 / 10;
			maxHit = added ? maxHit : maxHit * 5 / 4;
		}
		if (l.weaponStartsWith(RAT_BONE_WEAPONS))
		{
			maxHit += 10;
		}

		RangedDefenceType defenceType = category == null || category.getRangedDefenceType() == null
			? RangedDefenceType.STANDARD : category.getRangedDefenceType();
		int defenceRoll = raidDefenceRoll(defenceRoll(target.defenceLevelAt(hpFraction, options.getDrain()),
			target.defenceBonus(CombatType.RANGED, defenceType)), target, options);
		double accuracy = accuracy(attackRoll, defenceRoll);

		List<HitRoll> rolls = new ArrayList<>();
		int hitpoints = options.getTargetHitpoints() != null ? options.getTargetHitpoints()
			: (int) (target.getHitpoints() * Math.max(0, Math.min(1, hpFraction)));
		rolls.add(EnchantedBolts.apply(l, target, HitRoll.uniform(accuracy, maxHit), maxHit, hitpoints, options));
		if (l.weaponStartsWith("darkbow"))
		{
			rolls.add(HitRoll.uniform(accuracy, maxHit));
		}
		return new AttackModel(rolls, style, null, attackRoll, defenceRoll, maxHit);
	}

	private static AttackModel magic(Loadout l, MonsterStats target, CombatStyle style, CalcOptions options)
	{
		if (style.getStance() == Stance.CASTING || style.getStance() == Stance.DEFENSIVE_CASTING)
		{
			return AttackModel.unsupported("autocast spells are not modelled yet", style);
		}
		int base = poweredStaffBaseMaxHit(l);
		if (base < 0)
		{
			return AttackModel.unsupported("unknown powered staff: " + l.getWeaponName(), style);
		}

		// Tumeken's shadow triples your magic bonuses, and quadruples them inside ToA
		int shadow = !l.weaponStartsWith("tumeken'sshadow") ? 1 : target.isTombsOfAmascut() ? 4 : 3;

		int effMagic = applyPercent(l.getMagicLevel(), l.getMagicAttackPrayer())
			+ (style.getStance() == Stance.ACCURATE ? 2 : 0) + 9;
		if (hasVoid(l, "voidmagehelm"))
		{
			effMagic = effMagic * 29 / 20;
		}

		int attackRoll = effMagic * (l.getMagicBonus() * shadow + 64);

		Salve salve = salve(l);
		boolean undead = target.hasAttribute("undead");
		int salveDamageTenths = 0;
		if (undead && salve == Salve.EI)
		{
			attackRoll = attackRoll * 6 / 5;
			salveDamageTenths = 200;
		}
		else if (undead && salve == Salve.I)
		{
			attackRoll = attackRoll * 23 / 20;
			salveDamageTenths = 150;
		}
		boolean slayer = salveDamageTenths == 0 && options.isOnSlayerTask() && wearsSlayerHelm(l, true);
		if (slayer)
		{
			attackRoll = attackRoll * 23 / 20;
		}

		// Magic damage %, in tenths of a percent so the sum stays exact
		int gearTenths = (int) Math.round(l.getMagicDamagePercent() * 10);
		int bonusTenths = Math.min(1000, gearTenths * shadow)
			+ (hasVoid(l, "voidmagehelm") && hasEliteVoid(l) ? 50 : 0)
			+ salveDamageTenths
			+ l.getMagicDamagePrayer() * 10;
		int maxHit = base * (1000 + bonusTenths) / 1000;
		if (slayer)
		{
			maxHit = maxHit * 23 / 20;
		}
		if (hasRevenantBonus(l, target))
		{
			attackRoll = attackRoll * 3 / 2;
			maxHit = maxHit * 3 / 2;
		}

		int defenceRoll = raidDefenceRoll(defenceRoll(target.magicDefenceLevel(options.getDrain()),
			target.getDmagic() - options.getDrain().getMagicBonus()), target, options);
		List<HitRoll> rolls = Collections.singletonList(HitRoll.uniform(accuracy(attackRoll, defenceRoll), maxHit));
		return new AttackModel(rolls, style, null, attackRoll, defenceRoll, maxHit);
	}

	/**
	 * Base max hit of the built-in spell of powered staves, from the boosted magic level.
	 *
	 * @return -1 if the weapon isn't a powered staff we know
	 */
	static int poweredStaffBaseMaxHit(Loadout l)
	{
		int level = l.getMagicLevel();
		if (l.weaponContains("uncharged"))
		{
			return -1;
		}
		if (l.weaponStartsWith("tridentoftheseas"))
		{
			return level / 3 - 5;
		}
		if (l.weaponStartsWith("tridentoftheswamp"))
		{
			return level / 3 - 2;
		}
		if (l.weaponStartsWith("sanguinestistaff", "holysanguinestistaff"))
		{
			return level / 3;
		}
		if (l.weaponStartsWith("tumeken'sshadow"))
		{
			return level / 3 + 1;
		}
		if (l.weaponStartsWith("warpedsceptre"))
		{
			return (8 * level + 96) / 37;
		}
		if (l.weaponStartsWith("accursedsceptre", "eyeofayak"))
		{
			return level / 3 - 6;
		}
		if (l.weaponStartsWith("thammaron'ssceptre"))
		{
			return level / 3 - 8;
		}
		return -1;
	}

	private static boolean hasRevenantBonus(Loadout l, MonsterStats target)
	{
		// The uncharged ones are called "Craw's bow (u)"
		return "Wilderness".equals(target.getCategory()) && l.weaponStartsWith(REVENANT_WEAPONS) && !l.getWeaponKey().endsWith("(u)");
	}

	private static String unmodelledEffect(Loadout l, CombatStyle style, MonsterStats target)
	{
		if (l.weaponStartsWith(DEMONBANE_WEAPONS) && target.hasAttribute("demon"))
		{
			return "demonbane isn't modelled yet: " + l.getWeaponName();
		}
		if (l.weaponStartsWith(RAT_BONE_WEAPONS) && !target.hasAttribute("rat"))
		{
			return l.getWeaponName() + " only hurts rats";
		}
		if ("King Black Dragon".equals(target.getName()) && hasRevenantBonus(l, target))
		{
			return "the Wilderness bonus of " + l.getWeaponName() + " may not work in his lair";
		}
		if ("Royal Titans".equals(target.getEncounter()) && style.getType() == CombatType.RANGED)
		{
			return "Royal Titans: ranged accuracy depends on how far away you stand";
		}
		if (l.weaponContains(UNMODELLED_WEAPONS))
		{
			return "weapon effect not modelled yet: " + l.getWeaponName();
		}
		if (l.weaponStartsWith("bowoffaerdhinen", "crystalbow")
			&& l.wearsStartingWith("crystalhelm", "crystalbody", "crystallegs"))
		{
			return "crystal armour set bonus not modelled yet";
		}
		if (style.getType() == CombatType.CRUSH && l.wearsStartingWith("inquisitor's"))
		{
			return "inquisitor's armour bonus not modelled yet";
		}
		if (l.weaponStartsWith("toktz", "tzhaar")
			&& l.wearsStartingWith("berserkernecklace", "obsidianhelmet", "obsidianplatebody", "obsidianplatelegs"))
		{
			return "obsidian armour and berserker necklace bonuses not modelled yet";
		}
		return null;
	}

	/**
	 * Twisted bow scaling against the target's magic, in percent.
	 */
	static int twistedBowPercent(int magic, boolean accuracy)
	{
		int factor = accuracy ? 10 : 14;
		int base = accuracy ? 140 : 250;
		int t2 = (3 * magic - factor) / 100;
		int t3 = 3 * magic / 10 - 10 * factor;
		t3 = t3 * t3 / 100;
		return Math.max(0, Math.min(base, base + t2 - t3));
	}

	static double accuracy(int attackRoll, int defenceRoll)
	{
		if (attackRoll > defenceRoll)
		{
			return 1.0 - (defenceRoll + 2.0) / (2.0 * (attackRoll + 1.0));
		}
		return attackRoll / (2.0 * (defenceRoll + 1.0));
	}

	/** Osmumten's fang: two accuracy rolls, either may succeed. */
	static double fangAccuracy(int a, int d)
	{
		if (a >= d)
		{
			return 1.0 - (d + 2.0) * (2.0 * d + 3.0) / (6.0 * (a + 1.0) * (a + 1.0));
		}
		return a * (4.0 * a + 5.0) / (6.0 * (a + 1.0) * (d + 1.0));
	}

	static int defenceRoll(int level, int bonus)
	{
		return Math.max(0, (level + 9) * (bonus + 64));
	}

	/**
	 * ToA raises every monster's defence roll (not its defence level) by 2% per 5 raid levels:
	 * roll * (250 + raid level) / 250, as the OSRS Wiki DPS calculator does. Path levels and party
	 * size only change hitpoints, so they don't matter here.
	 */
	static int raidDefenceRoll(int roll, MonsterStats target, CalcOptions options)
	{
		if (!target.isTombsOfAmascut() || options.getToaRaidLevel() <= 0)
		{
			return roll;
		}
		return (int) ((long) roll * (250 + options.getToaRaidLevel()) / 250);
	}

	private static int applyPercent(int level, int percent)
	{
		return level * percent / 100;
	}

	private static int meleeAttackBonus(Loadout l, CombatType type)
	{
		switch (type)
		{
			case STAB:
				return l.getStabBonus();
			case SLASH:
				return l.getSlashBonus();
			default:
				return l.getCrushBonus();
		}
	}

	private enum Salve
	{
		NONE, PLAIN, E, I, EI
	}

	private static Salve salve(Loadout l)
	{
		if (l.wearsExactly("salveamulet(ei)"))
		{
			return Salve.EI;
		}
		if (l.wearsExactly("salveamulet(i)"))
		{
			return Salve.I;
		}
		if (l.wearsExactly("salveamulet(e)"))
		{
			return Salve.E;
		}
		if (l.wearsExactly("salveamulet"))
		{
			return Salve.PLAIN;
		}
		return Salve.NONE;
	}

	private static boolean wearsSlayerHelm(Loadout l, boolean imbuedOnly)
	{
		for (String item : l.getGear())
		{
			if (item.contains("slayerhelmet") || item.startsWith("blackmask"))
			{
				if (!imbuedOnly || item.endsWith("(i)"))
				{
					return true;
				}
			}
		}
		return false;
	}

	/** Top, robe, gloves and the given helm, regular or elite. */
	private static boolean hasVoid(Loadout l, String helm)
	{
		return l.wearsStartingWith(helm)
			&& l.wearsStartingWith("voidknighttop", "elitevoidtop")
			&& l.wearsStartingWith("voidknightrobe", "elitevoidrobe")
			&& l.wearsStartingWith("voidknightgloves");
	}

	private static boolean hasEliteVoid(Loadout l)
	{
		return l.wearsStartingWith("elitevoidtop") && l.wearsStartingWith("elitevoidrobe");
	}
}
