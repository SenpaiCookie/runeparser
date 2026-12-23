package com.runeparser.calc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import java.util.Arrays;
import java.util.Collections;
import org.junit.Test;

/**
 * Expected values are worked out by hand from the OSRS Wiki formulas (see the comments).
 */
public class DamageCalculatorTest
{
	private static MonsterStats graardor()
	{
		MonsterStats m = new MonsterStats();
		m.setName("General Graardor");
		m.setIds(new int[]{2215});
		m.setSize(4);
		m.setHitpoints(255);
		m.setDefenceLevel(250);
		m.setMagicLevel(80);
		m.setDstab(90);
		m.setDslash(90);
		m.setDcrush(90);
		m.setDmagic(298);
		m.setDlight(90);
		m.setDstandard(90);
		m.setDheavy(90);
		return m;
	}

	private static MonsterStats vorkath()
	{
		MonsterStats m = new MonsterStats();
		m.setName("Vorkath");
		m.setIds(new int[]{8061});
		m.setSize(7);
		m.setHitpoints(750);
		m.setDefenceLevel(214);
		m.setMagicLevel(150);
		m.setDstab(26);
		m.setDslash(108);
		m.setDcrush(108);
		m.setDmagic(240);
		m.setDlight(26);
		m.setDstandard(26);
		m.setDheavy(26);
		m.setAttributes(Arrays.asList("dragon", "undead", "fiery"));
		return m;
	}

	private static MonsterStats zulrahSerpentine()
	{
		MonsterStats m = new MonsterStats();
		m.setName("Zulrah");
		m.setIds(new int[]{2042});
		m.setSize(5);
		m.setHitpoints(500);
		m.setDefenceLevel(300);
		m.setMagicLevel(300);
		m.setDmagic(-45);
		m.setDlight(50);
		m.setDstandard(50);
		m.setDheavy(50);
		return m;
	}

	private static Loadout.LoadoutBuilder maxedNoGear()
	{
		return Loadout.builder()
			.attackLevel(99)
			.strengthLevel(99)
			.rangedLevel(99)
			.magicLevel(99);
	}

	@Test
	public void whipLashWithPietyAgainstGraardor()
	{
		Loadout loadout = maxedNoGear()
			.meleeAttackPrayer(120)
			.meleeStrengthPrayer(123)
			.slashBonus(82)
			.strengthBonus(82)
			.weaponCategory(WeaponCategory.WHIP)
			.styleIndex(1) // lash: slash, controlled
			.weaponName("Abyssal whip")
			.build();

		AttackModel model = DamageCalculator.compute(loadout, graardor(), 1.0, CalcOptions.builder().build());

		assertTrue(model.isSupported());
		// floor(99 * 1.20) + 1 + 8 = 127; 127 * (82 + 64)
		assertEquals(18542, model.getAttackRoll());
		// (250 + 9) * (90 + 64)
		assertEquals(39886, model.getDefenceRoll());
		// effective strength floor(99 * 1.23) + 1 + 8 = 130; (130 * 146 + 320) / 640 = 30
		assertEquals(30, model.getMaxHit());
		assertEquals(1, model.getRolls().size());
		assertEquals(18542 / (2.0 * 39887), model.getRolls().get(0).getAccuracy(), 1e-9);
	}

	@Test
	public void dragonHunterCrossbowAgainstVorkath()
	{
		Loadout loadout = maxedNoGear()
			.rangedAttackPrayer(120)
			.rangedStrengthPrayer(123)
			.rangedBonus(95)
			.ammoRangedStrengthBonus(122)
			.weaponCategory(WeaponCategory.CROSSBOW)
			.styleIndex(1) // rapid
			.weaponName("Dragon hunter crossbow")
			.gear(Collections.singletonList("dragonhuntercrossbow"))
			.build();

		AttackModel model = DamageCalculator.compute(loadout, vorkath(), 1.0, CalcOptions.builder().build());

		assertTrue(model.isSupported());
		// floor(99 * 1.20) + 8 = 126; 126 * (95 + 64) = 20034; * 1.3 (dragonbane)
		assertEquals(26044, model.getAttackRoll());
		// floor(99 * 1.23) + 8 = 129; (129 * 186 + 320) / 640 = 37; * 1.25
		assertEquals(46, model.getMaxHit());
		// (214 + 9) * (26 + 64), heavy ranged defence
		assertEquals(20070, model.getDefenceRoll());
		assertEquals(1 - 20072 / (2.0 * 26045), model.getRolls().get(0).getAccuracy(), 1e-9);
	}

	@Test
	public void tumekensShadowAgainstZulrah()
	{
		Loadout loadout = maxedNoGear()
			.magicAttackPrayer(125)
			.magicDamagePrayer(4)
			.magicBonus(100)
			.magicDamagePercent(10)
			.weaponCategory(WeaponCategory.POWERED_STAFF)
			.styleIndex(0) // accurate
			.weaponName("Tumeken's shadow")
			.build();

		AttackModel model = DamageCalculator.compute(loadout, zulrahSerpentine(), 1.0, CalcOptions.builder().build());

		assertTrue(model.isSupported());
		// floor(99 * 1.25) + 2 + 9 = 134; 134 * (100 * 3 + 64)
		assertEquals(48776, model.getAttackRoll());
		// base 99 / 3 + 1 = 34; 34 * (1 + 0.30 + 0.04) = 45.56
		assertEquals(45, model.getMaxHit());
		// (300 + 9) * (-45 + 64)
		assertEquals(5871, model.getDefenceRoll());
	}

	@Test
	public void toaRaidLevelRaisesTheDefenceRollOfToaMonstersOnly()
	{
		Loadout loadout = maxedNoGear()
			.slashBonus(100)
			.strengthBonus(100)
			.weaponCategory(WeaponCategory.SCYTHE)
			.styleIndex(1)
			.weaponName("Abyssal tentacle")
			.build();
		MonsterStats zebak = graardor();
		zebak.setCategory("Tombs of Amascut");
		CalcOptions level300 = CalcOptions.builder().toaRaidLevel(300).build();

		int base = DamageCalculator.compute(loadout, zebak, 1.0, CalcOptions.builder().build()).getDefenceRoll();
		// 2% per 5 raid levels, on the roll: 300 levels = +120%
		assertEquals((int) ((long) base * 550 / 250), DamageCalculator.compute(loadout, zebak, 1.0, level300).getDefenceRoll());
		assertEquals(base, DamageCalculator.compute(loadout, graardor(), 1.0, level300).getDefenceRoll());
	}

	@Test
	public void scytheHitsThreeTimesOnLargeBosses()
	{
		Loadout loadout = maxedNoGear()
			.slashBonus(100)
			.strengthBonus(100)
			.weaponCategory(WeaponCategory.SCYTHE)
			.styleIndex(1)
			.weaponName("Scythe of vitur")
			.build();

		AttackModel model = DamageCalculator.compute(loadout, graardor(), 1.0, CalcOptions.builder().build());

		assertEquals(3, model.getRolls().size());
		int max = model.getMaxHit();
		assertEquals(max, model.getRolls().get(0).getMaxHit());
		assertEquals(max / 2, model.getRolls().get(1).getMaxHit());
		assertEquals(max / 2 / 2, model.getRolls().get(2).getMaxHit());
	}

	@Test
	public void unknownWeaponTypeIsUnsupported()
	{
		Loadout loadout = maxedNoGear().weaponCategory(null).weaponName("Something new").build();
		AttackModel model = DamageCalculator.compute(loadout, graardor(), 1.0, CalcOptions.builder().build());
		assertFalse(model.isSupported());
	}

	private static Loadout crossbow(String weapon, String bolts)
	{
		return maxedNoGear().weaponCategory(WeaponCategory.CROSSBOW).styleIndex(1).weaponName(weapon)
			.rangedBonus(150).rangedStrengthBonus(60).ammoRangedStrengthBonus(100)
			.gear(Arrays.asList(weapon.toLowerCase().replace(" ", ""), bolts)).build();
	}

	/** The mean of a hit that landed, where a 0 counts as 1. */
	private static double mean(int min, int max)
	{
		return (min + max) / 2.0 + (min == 0 ? 1.0 / (max + 1) : 0);
	}

	private static double expected(Loadout loadout, MonsterStats target, CalcOptions options)
	{
		return DamageCalculator.compute(loadout, target, 1.0, options).expectedDamage();
	}

	@Test
	public void diamondBoltsSometimesCantMissAndHitHarder()
	{
		CalcOptions options = CalcOptions.builder().build();
		AttackModel plain = DamageCalculator.compute(crossbow("Dragon crossbow", "dragonbolts"), graardor(), 1.0, options);
		AttackModel diamond = DamageCalculator.compute(crossbow("Dragon crossbow", "diamonddragonbolts(e)"), graardor(), 1.0, options);
		int max = plain.getMaxHit(), stronger = max * 115 / 100;
		double accuracy = plain.getRolls().get(0).getAccuracy();

		assertEquals(stronger, diamond.getMaxHit());
		assertEquals(0.1 + 0.9 * accuracy, diamond.getRolls().get(0).getAccuracy(), 1e-9);
		assertEquals(0.1 * mean(0, stronger) + 0.9 * accuracy * mean(0, max), diamond.expectedDamage(), 1e-9);

		// Half as often with Ascension crossbows, a tenth more often after the diary, stronger with a Zaryte crossbow
		assertEquals(0.05 * mean(0, stronger) + 0.95 * accuracy * mean(0, max),
			expected(crossbow("Ascension crossbows", "diamondascensionbolts(e)"), graardor(), options), 1e-9);
		assertEquals(0.11 * mean(0, stronger) + 0.89 * accuracy * mean(0, max),
			expected(crossbow("Dragon crossbow", "diamondbolts(e)"), graardor(), options.toBuilder().kandarinHardDiary(true).build()), 1e-9);
		assertEquals(max * 126 / 100, DamageCalculator.compute(crossbow("Zaryte crossbow", "diamonddragonbolts(e)"), graardor(), 1.0, options).getMaxHit());
	}

	@Test
	public void rubyBoltsTakeAShareOfWhatTheTargetHasLeft()
	{
		CalcOptions options = CalcOptions.builder().build();
		Loadout ruby = crossbow("Dragon crossbow", "rubydragonbolts(e)");
		AttackModel plain = DamageCalculator.compute(crossbow("Dragon crossbow", "dragonbolts"), graardor(), 1.0, options);
		double normal = plain.expectedDamage();

		assertEquals(0.06 * 80 + 0.94 * normal, expected(ruby, graardor(), options.toBuilder().targetHitpoints(400).build()), 1e-9);
		assertEquals("at most 100", 0.06 * 100 + 0.94 * normal, expected(ruby, graardor(), options.toBuilder().targetHitpoints(2500).build()), 1e-9);
		assertEquals("a Zaryte crossbow's at most 110", 110,
			DamageCalculator.compute(crossbow("Zaryte crossbow", "rubydragonbolts(e)"), graardor(), 1.0, options.toBuilder().targetHitpoints(2500).build()).getMaxHit());
		assertEquals("nothing left to take", 0.94 * normal, expected(ruby, graardor(), options.toBuilder().targetHitpoints(0).build()), 0.06 + 1e-9);
	}

	@Test
	public void someBoltEffectsNeedAHitOrTheRightTarget()
	{
		CalcOptions options = CalcOptions.builder().build();
		AttackModel plain = DamageCalculator.compute(crossbow("Dragon crossbow", "dragonbolts"), graardor(), 1.0, options);
		double accuracy = plain.getRolls().get(0).getAccuracy();
		AttackModel onyx = DamageCalculator.compute(crossbow("Dragon crossbow", "onyxdragonbolts(e)"), graardor(), 1.0, options);
		assertEquals(accuracy, onyx.getRolls().get(0).getAccuracy(), 1e-9);
		assertEquals(plain.getMaxHit() * 120 / 100, onyx.getMaxHit());

		MonsterStats undead = graardor();
		undead.setAttributes(Arrays.asList("undead"));
		assertEquals(plain.getMaxHit(), DamageCalculator.compute(crossbow("Dragon crossbow", "onyxdragonbolts(e)"), undead, 1.0, options).getMaxHit());
		MonsterStats dragon = graardor();
		dragon.setAttributes(Arrays.asList("dragon"));
		assertEquals(plain.getMaxHit(), DamageCalculator.compute(crossbow("Dragon crossbow", "dragonstonedragonbolts(e)"), dragon, 1.0, options).getMaxHit());
		assertTrue(expected(crossbow("Dragon crossbow", "dragonstonedragonbolts(e)"), graardor(), options) > plain.expectedDamage());
	}

	@Test
	public void autocastIsUnsupported()
	{
		Loadout loadout = maxedNoGear()
			.weaponCategory(WeaponCategory.STAFF)
			.styleIndex(4)
			.weaponName("Kodai wand")
			.build();
		AttackModel model = DamageCalculator.compute(loadout, graardor(), 1.0, CalcOptions.builder().build());
		assertFalse(model.isSupported());
		assertTrue(model.getRolls().isEmpty());
	}

	@Test
	public void twistedBowScaling()
	{
		// At 250 magic accuracy hits its 140% cap
		assertEquals(140, DamageCalculator.twistedBowPercent(250, true));
		// 250 + (750 - 14) / 100 - (75 - 140)^2 / 100 = 250 + 7 - 42
		assertEquals(215, DamageCalculator.twistedBowPercent(250, false));
		// Vorkath (150 magic): 140 + 4 - 30 and 250 + 4 - 90
		assertEquals(114, DamageCalculator.twistedBowPercent(150, true));
		assertEquals(164, DamageCalculator.twistedBowPercent(150, false));
	}

	@Test
	public void fangRollsAccuracyTwice()
	{
		int a = 20000;
		int d = 25000;
		assertTrue(DamageCalculator.fangAccuracy(a, d) > DamageCalculator.accuracy(a, d));
		assertTrue(DamageCalculator.fangAccuracy(d, a) > DamageCalculator.accuracy(d, a));
	}

	@Test
	public void vardorvisDefenceFallsWithHitpoints()
	{
		MonsterStats m = new MonsterStats();
		m.setDefenceLevel(215);
		m.setDefenceLevelAtZeroHp(145);
		assertEquals(215, m.defenceLevelAt(1.0));
		assertEquals(180, m.defenceLevelAt(0.5));
		assertEquals(145, m.defenceLevelAt(0.0));
	}

	@Test
	public void theShadowIsStrongerInsideToa()
	{
		Loadout loadout = maxedNoGear()
			.magicBonus(100)
			.magicDamagePercent(10)
			.weaponCategory(WeaponCategory.TUMEKENS_SHADOW)
			.styleIndex(0)
			.weaponName("Tumeken's shadow")
			.build();
		MonsterStats zebak = graardor();
		zebak.setCategory("Tombs of Amascut");
		AttackModel outside = DamageCalculator.compute(loadout, graardor(), 1.0, CalcOptions.builder().build());
		AttackModel inside = DamageCalculator.compute(loadout, zebak, 1.0, CalcOptions.builder().build());
		// Base 34, with +10% gear tripled and quadrupled
		assertEquals(44, outside.getMaxHit());
		assertEquals(47, inside.getMaxHit());
		assertEquals(outside.getAttackRoll() / 364 * 464, inside.getAttackRoll());
	}

	private static AttackModel compute(Loadout.LoadoutBuilder loadout, MonsterStats target)
	{
		return DamageCalculator.compute(loadout.build(), target, 1.0, CalcOptions.builder().build());
	}

	private static Loadout.LoadoutBuilder bow(String name)
	{
		return maxedNoGear().rangedBonus(70).rangedStrengthBonus(20).weaponCategory(WeaponCategory.BOW).styleIndex(1).weaponName(name);
	}

	@Test
	public void voidMageCountsStanceAndNine()
	{
		AttackModel model = compute(maxedNoGear()
			.weaponCategory(WeaponCategory.POWERED_STAFF).styleIndex(0).weaponName("Trident of the swamp")
			.gear(Arrays.asList("voidmagehelm", "voidknighttop", "voidknightrobe", "voidknightgloves")), graardor());
		// (99 + 2 + 9) * 1.45 = 159.5; no gear bonus
		assertEquals(159 * 64, model.getAttackRoll());
	}

	@Test
	public void onTaskTheDragonHunterCrossbowsBonusIsAdded()
	{
		Loadout loadout = maxedNoGear()
			.rangedAttackPrayer(120).rangedStrengthPrayer(123).rangedBonus(95).ammoRangedStrengthBonus(122)
			.weaponCategory(WeaponCategory.CROSSBOW).styleIndex(1).weaponName("Dragon hunter crossbow")
			.gear(Arrays.asList("dragonhuntercrossbow", "slayerhelmet(i)"))
			.build();
		MonsterStats hydra = vorkath();
		hydra.setAttributes(Collections.singletonList("dragon"));
		AttackModel model = DamageCalculator.compute(loadout, hydra, 1.0, CalcOptions.builder().onSlayerTask(true).build());
		// 37 * (1 + 0.15 + 0.25), not 37 * 1.15 * 1.25 = 52
		assertEquals(51, model.getMaxHit());
		// Accuracy is multiplied: 20034 * 1.15 = 23039, * 1.3
		assertEquals(29950, model.getAttackRoll());
	}

	@Test
	public void theTwistedBowUsesTheHigherOfMagicLevelAndBonus()
	{
		MonsterStats muspah = graardor();
		muspah.setMagicLevel(150);
		int byLevel = compute(bow("Twisted bow"), muspah).getMaxHit();
		muspah.setMagicAttackBonus(280);
		assertEquals(250, muspah.twistedBowMagic(DefenceDrain.NONE));
		assertTrue(compute(bow("Twisted bow"), muspah).getMaxHit() > byLevel);
		muspah.setAttributes(Collections.singletonList("xerician"));
		assertEquals(280, muspah.twistedBowMagic(DefenceDrain.NONE));
	}

	@Test
	public void revenantWeaponsAreStrongerInTheWildernessWhileCharged()
	{
		MonsterStats callisto = graardor();
		callisto.setCategory("Wilderness");
		AttackModel elsewhere = compute(bow("Webweaver bow"), graardor());
		AttackModel charged = compute(bow("Webweaver bow"), callisto);
		assertEquals(elsewhere.getAttackRoll() * 3 / 2, charged.getAttackRoll());
		assertEquals(elsewhere.getMaxHit() * 3 / 2, charged.getMaxHit());
		assertEquals(elsewhere.getMaxHit(), compute(bow("Webweaver bow (u)"), callisto).getMaxHit());
	}

	@Test
	public void ratBoneWeaponsOnlyWorkOnRats()
	{
		Loadout.LoadoutBuilder mace = maxedNoGear().crushBonus(50).strengthBonus(50).weaponCategory(WeaponCategory.SPIKED)
			.styleIndex(0);
		MonsterStats scurrius = graardor();
		scurrius.setAttributes(Collections.singletonList("rat"));
		int plain = compute(mace.weaponName("Dragon mace"), scurrius).getMaxHit();
		assertEquals(plain + 10, compute(mace.weaponName("Bone mace"), scurrius).getMaxHit());
		assertFalse(compute(mace, graardor()).isSupported());
	}

	@Test
	public void whatIsntModelledIsLeftOut()
	{
		MonsterStats kril = graardor();
		kril.setAttributes(Collections.singletonList("demon"));
		assertFalse(compute(bow("Scorching bow"), kril).isSupported());
		assertTrue(compute(bow("Scorching bow"), graardor()).isSupported());

		MonsterStats titan = graardor();
		titan.setBoss("Royal Titans");
		assertFalse(compute(bow("Magic shortbow"), titan).isSupported());
	}

	@Test
	public void bossesThatLimitDamageAreCounted()
	{
		Loadout.LoadoutBuilder strong = maxedNoGear().slashBonus(150).strengthBonus(200)
			.weaponCategory(WeaponCategory.WHIP).styleIndex(0).weaponName("Abyssal whip");
		MonsterStats verzik = graardor();
		verzik.setName("Verzik Vitur");
		verzik.setVariant("Normal mode, phase 1");
		assertEquals(10, compute(strong, verzik).getMaxHit());
		verzik.setVariant("Normal mode, phase 2");
		assertTrue(compute(strong, verzik).getMaxHit() > 10);

		MonsterStats blueMoon = graardor();
		int plain = compute(strong, blueMoon).getMaxHit();
		blueMoon.setFlatArmour(-5);
		assertEquals(plain + 5, compute(strong, blueMoon).getMaxHit());
	}

	@Test
	public void twoHitWeaponsSplitTheirMaxHit()
	{
		AttackModel model = compute(maxedNoGear().slashBonus(80).strengthBonus(81)
			.weaponCategory(WeaponCategory.WHIP).styleIndex(0).weaponName("Sulphur blades"), graardor());
		assertEquals(2, model.getRolls().size());
		int whole = compute(maxedNoGear().slashBonus(80).strengthBonus(81)
			.weaponCategory(WeaponCategory.WHIP).styleIndex(0).weaponName("Abyssal whip"), graardor()).getMaxHit();
		assertEquals(whole, model.getRolls().get(0).getMaxHit() + model.getRolls().get(1).getMaxHit());
	}
}
