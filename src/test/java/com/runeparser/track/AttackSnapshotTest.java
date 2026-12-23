package com.runeparser.track;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.runeparser.calc.Loadout;
import org.junit.Test;

public class AttackSnapshotTest
{
	private static AttackSnapshot attack(String weapon, boolean special)
	{
		return new AttackSnapshot(100, Loadout.builder().weaponName(weapon).attackSpeed(4).build(), special);
	}

	@Test
	public void hitsplatsOnTheAttacksOwnTickBelongToSomethingElse()
	{
		// A thrall hitting on the tick you swing must not take your attack
		assertEquals(101, attack("Scythe of Vitur", false).earliestHitTick());
	}

	@Test
	public void onlyWhatSweepsCanHitSomethingElseThanItsTarget()
	{
		AttackSnapshot whip = attack("Abyssal whip", false);
		AttackSnapshot scythe = attack("Scythe of Vitur", false);
		AttackSnapshot halberd = attack("Crystal halberd", true);
		for (AttackSnapshot attack : new AttackSnapshot[]{whip, scythe, halberd})
		{
			attack.target = new FakeGame.Monster(2215, "General Graardor", 7).npc;
			assertTrue(attack.canHit(7));
		}
		assertFalse(whip.canHit(8));
		assertTrue(scythe.canHit(8));
		assertTrue(halberd.canHit(8));
	}

	@Test
	public void onlyClawSpecialsHitOverTwoTicks()
	{
		assertTrue(attack("Dragon claws", true).hitsOverTwoTicks());
		assertTrue(attack("Burning claws", true).hitsOverTwoTicks());
		assertFalse(attack("Dragon claws", false).hitsOverTwoTicks());
		assertFalse(attack("Crystal halberd", true).hitsOverTwoTicks());
	}
}
