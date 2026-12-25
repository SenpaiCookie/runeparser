package com.runeparser.track;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.runeparser.calc.CombatType;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.runelite.api.Skill;
import org.junit.Test;

public class XpSplitTest
{
	private static List<Integer> hits(Integer... values)
	{
		return new ArrayList<>(Arrays.asList(values));
	}

	/** Gives melee XP the way the game does (4 per damage in the skill, 4/3 Hitpoints), in whole numbers. */
	private static int give(XpSplit split, int tick, int damage, int[] totals)
	{
		totals[0] += Math.round(damage * 4f);
		totals[1] += Math.round(damage * 4 / 3f);
		split.onXp(tick, Skill.STRENGTH, totals[0]);
		split.onXp(tick, Skill.HITPOINTS, totals[1]);
		return split.claim(tick, CombatType.SLASH);
	}

	@Test
	public void aThrallHitOnTheScythesTickIsSplitOff()
	{
		XpSplit split = new XpSplit();
		int[] totals = {100_000, 100_000};
		split.onXp(0, Skill.STRENGTH, totals[0]);
		split.onXp(0, Skill.HITPOINTS, totals[1]);

		// A few clean scythe attacks teach the XP per damage
		int tick = 10;
		for (List<Integer> clean : Arrays.asList(hits(20, 10, 5), hits(30, 15, 7), hits(12, 6, 3)))
		{
			int xp = give(split, tick, clean.stream().mapToInt(Integer::intValue).sum(), totals);
			assertTrue(split.splitOff(clean, xp, CombatType.SLASH, true).isEmpty());
			tick += 5;
		}

		// 28 + 25 + 8 = 61 is yours; the 2 landed on the same tick from your thrall
		List<Integer> group = hits(2, 28, 25, 8);
		int xp = give(split, tick, 61, totals);
		assertEquals(Arrays.asList(2), split.splitOff(group, xp, CombatType.SLASH, true));
		assertEquals(Arrays.asList(28, 25, 8), group);
	}

	/** Melee XP at a boss's XP bonus, in whole numbers like the game. */
	private static int giveAt(XpSplit split, int tick, int damage, double bonus, int[] totals)
	{
		totals[0] += (int) Math.round(damage * 4 * (1 + bonus / 100));
		totals[1] += (int) Math.round(damage * 4 / 3.0 * (1 + bonus / 100));
		split.onXp(tick, Skill.STRENGTH, totals[0]);
		split.onXp(tick, Skill.HITPOINTS, totals[1]);
		return split.claim(tick, CombatType.SLASH);
	}

	/** Three clean attacks at this bonus, from tick 20: enough for the fight to confirm its XP per damage. */
	private static void cleanAttacks(XpSplit split, double bonus, int[] totals)
	{
		int tick = 20;
		for (List<Integer> clean : Arrays.asList(hits(20, 10), hits(40, 20), hits(12, 6)))
		{
			int xp = giveAt(split, tick, clean.stream().mapToInt(Integer::intValue).sum(), bonus, totals);
			split.splitOff(clean, xp, CombatType.SLASH, true, tick + 1);
			tick += 5;
		}
	}

	@Test
	public void otherDamageOnTheFirstAttacksDoesNotBlurTheRate()
	{
		XpSplit split = new XpSplit();
		split.setBonus(55.0); // Vardorvis
		int[] totals = {0, 0};
		split.onXp(0, Skill.STRENGTH, 0);
		split.onXp(0, Skill.HITPOINTS, 0);

		// A thrall and recoil land together with the scythe; all of it is found, also the last 1
		int tick = 10;
		List<List<Integer>> notMine = new ArrayList<>();
		for (List<Integer> group : Arrays.asList(hits(16, 0), hits(3, 3), hits(8, 5, 1), hits(31, 0, 2), hits(1, 24, 7)))
		{
			int other = group.size() == 2 ? 0 : group.contains(24) || group.contains(8) ? 1 : 2;
			int xp = giveAt(split, tick, group.stream().mapToInt(Integer::intValue).sum() - other, 55, totals);
			notMine.add(split.splitOff(group, xp, CombatType.SLASH, true, tick + 1));
			split.catchUp().forEach(late -> notMine.add(late.hitsplats));
			tick += 5;
		}
		notMine.removeIf(List::isEmpty);
		assertEquals(Arrays.asList(Arrays.asList(1), Arrays.asList(2), Arrays.asList(1)), notMine);
	}

	@Test
	public void theTablesBonusIsUsedOnceTheFightsXpAgreesWithIt()
	{
		XpSplit split = new XpSplit();
		split.setBonus(20.0); // Scurrius, solo
		int[] totals = {0, 0};
		split.onXp(0, Skill.STRENGTH, 0);
		split.onXp(0, Skill.HITPOINTS, 0);

		// 30 + 15 + 7 = 52 is yours, the 3 a thrall's; the table isn't trusted on its own
		List<Integer> first = hits(30, 3, 15, 7);
		int xp = giveAt(split, 10, 52, 20, totals);
		assertTrue("waits for the fight to confirm the rate", split.splitOff(first, xp, CombatType.SLASH, true, 11).isEmpty());

		cleanAttacks(split, 20, totals);
		List<XpSplit.Split> late = split.catchUp();
		assertEquals(1, late.size());
		assertEquals(Arrays.asList(3), late.get(0).hitsplats);
		assertEquals(Arrays.asList(30, 15, 7), first);
		assertEquals(16 / 3.0 * 1.2, split.bestXpPerDamage(CombatType.SLASH), 1e-9);
	}

	@Test
	public void aWrongTableBonusIsReplacedByTheFightsOwnXp()
	{
		// Post-quest and Awakened Vardorvis share NPC ids: the table may say 95% while the game gives 55%
		XpSplit split = new XpSplit();
		split.setBonus(95.0);
		int[] totals = {0, 0};
		split.onXp(0, Skill.STRENGTH, 0);
		split.onXp(0, Skill.HITPOINTS, 0);

		List<Integer> scythe = hits(3, 43, 16);
		int xp = giveAt(split, 10, 59, 55, totals);
		assertTrue(split.splitOff(scythe, xp, CombatType.SLASH, true, 11).isEmpty());

		cleanAttacks(split, 55, totals);
		List<XpSplit.Split> late = split.catchUp();
		assertEquals(1, late.size());
		assertEquals(Arrays.asList(3), late.get(0).hitsplats);
		assertEquals(Arrays.asList(43, 16), scythe);
	}

	@Test
	public void aFightTooShortToLearnTheRateFallsBackToTheTable()
	{
		XpSplit split = new XpSplit();
		split.setBonus(20.0);
		int[] totals = {0, 0};
		split.onXp(0, Skill.STRENGTH, 0);
		split.onXp(0, Skill.HITPOINTS, 0);

		List<Integer> only = hits(30, 3, 15, 7);
		int xp = giveAt(split, 10, 52, 20, totals);
		assertTrue(split.splitOff(only, xp, CombatType.SLASH, true, 11).isEmpty());
		assertTrue("not trusted yet", split.catchUp().isEmpty());

		List<XpSplit.Split> atTheEnd = split.flush();
		assertEquals(1, atTheEnd.size());
		assertEquals(Arrays.asList(3), atTheEnd.get(0).hitsplats);
	}

	@Test
	public void attacksBeforeTheRateIsKnownAreCheckedOnceItIs()
	{
		XpSplit split = new XpSplit();
		int[] totals = {0, 0};
		split.onXp(0, Skill.STRENGTH, 0);
		split.onXp(0, Skill.HITPOINTS, 0);

		// The very first scythe attack shares its tick with a thrall hit of 3
		List<Integer> first = hits(30, 15, 7, 3);
		int xp = give(split, 10, 52, totals);
		assertTrue("too early to tell", split.splitOff(first, xp, CombatType.SLASH, true, 11).isEmpty());
		assertTrue(split.catchUp().isEmpty());

		int tick = 15;
		for (List<Integer> clean : Arrays.asList(hits(20, 10, 5), hits(40, 20, 10), hits(12, 6, 3)))
		{
			xp = give(split, tick, clean.stream().mapToInt(Integer::intValue).sum(), totals);
			split.splitOff(clean, xp, CombatType.SLASH, true, tick + 1);
			tick += 5;
		}

		List<XpSplit.Split> late = split.catchUp();
		assertEquals(1, late.size());
		assertEquals(11, late.get(0).tick);
		assertEquals(Arrays.asList(3), late.get(0).hitsplats);
		assertEquals("the attack's own list is fixed too", Arrays.asList(30, 15, 7), first);
		assertTrue("each attack is only checked once", split.catchUp().isEmpty());
	}

	@Test
	public void hitsTheXpExplainsAreKept()
	{
		XpSplit split = new XpSplit();
		int[] totals = {0, 0};
		split.onXp(0, Skill.STRENGTH, 0);
		split.onXp(0, Skill.HITPOINTS, 0);
		for (int i = 0; i < 4; i++)
		{
			List<Integer> group = hits(40, 20, 10);
			int xp = give(split, 10 + i * 5, 70, totals);
			assertTrue(split.splitOff(group, xp, CombatType.SLASH, true).isEmpty());
			assertEquals(3, group.size());
		}
	}

	@Test
	public void picksTheFewestHitsplatsThatMakeUpTheDifference()
	{
		assertArrayEquals(new int[]{0}, XpSplit.bestRemoval(hits(3, 30, 12), 3.1));
		assertArrayEquals(new int[]{3}, XpSplit.bestRemoval(hits(1, 1, 11, 5), 5.2));
		assertNull("nothing adds up to it", XpSplit.bestRemoval(hits(30, 12), 6));
		assertNull("one hitsplat can't be split", XpSplit.bestRemoval(hits(30), 30));
	}

	@Test
	public void xpIsOnlyCountedOnce()
	{
		XpSplit split = new XpSplit();
		split.onXp(0, Skill.ATTACK, 0);
		split.onXp(10, Skill.ATTACK, 100);
		assertEquals(100, split.claim(10, CombatType.STAB));
		assertEquals(0, split.claim(11, CombatType.STAB));
		assertEquals("magic XP comes with every cast, so only Hitpoints XP counts", 0, split.claim(10, CombatType.MAGIC));
	}

	@Test
	public void aSmallHitThatDoesNotFitTheXpIsNotTheAttacks()
	{
		XpSplit split = new XpSplit();
		split.onXp(0, Skill.HITPOINTS, 1000);
		split.onXp(10, Skill.HITPOINTS, 1067); // 50 damage at 4/3 XP each
		assertFalse(split.canBeFrom(10, CombatType.MAGIC, hits(3)));
		assertTrue(split.canBeFrom(10, CombatType.MAGIC, hits(50)));
		// Together with the thrall's on one tick
		assertTrue(split.canBeFrom(10, CombatType.MAGIC, hits(3, 50)));
		// Looking doesn't use the XP up
		assertEquals(67, split.claim(10, CombatType.MAGIC));
	}

	@Test
	public void withoutXpNothingIsRuledOut()
	{
		XpSplit split = new XpSplit();
		// At 200M XP no attack gives any
		assertTrue(split.canBeFrom(10, CombatType.MAGIC, hits(3)));
		split.onXp(0, Skill.HITPOINTS, 1000);
		split.onXp(10, Skill.HITPOINTS, 1067);
		split.claim(10, CombatType.MAGIC);
		// Once attacks do give XP, one without any is a miss
		assertFalse(split.canBeFrom(20, CombatType.MAGIC, hits(3)));
		assertTrue(split.canBeFrom(20, CombatType.MAGIC, hits(0)));
	}
}
