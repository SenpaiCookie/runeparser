package com.runeparser.track;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.runelite.api.HitsplatID;
import net.runelite.api.gameval.SpotanimID;
import org.junit.Test;

public class IncomingDamageTest
{
	@Test
	public void damageOnYouInEveryColourIsDamage()
	{
		assertEquals("damage", IncomingDamage.kind(HitsplatID.DAMAGE_ME));
		assertEquals("damage", IncomingDamage.kind(HitsplatID.DAMAGE_MAX_ME));
		assertEquals("damage", IncomingDamage.kind(HitsplatID.DAMAGE_ME_ORANGE));
		assertEquals("blocked", IncomingDamage.kind(HitsplatID.BLOCK_ME));
	}

	@Test
	public void damageOverTimeNamesItself()
	{
		assertEquals("poison", IncomingDamage.kind(HitsplatID.POISON));
		assertEquals("venom", IncomingDamage.kind(HitsplatID.VENOM));
		assertEquals("burn", IncomingDamage.kind(HitsplatID.BURN));
	}

	@Test
	public void damageOverTimeOnTheBossIsRecognised()
	{
		assertEquals("burn", IncomingDamage.damageOverTime(HitsplatID.BURN));
		assertEquals("bleed", IncomingDamage.damageOverTime(HitsplatID.BLEED));
		assertEquals("venom", IncomingDamage.damageOverTime(HitsplatID.VENOM));
		assertNull(IncomingDamage.damageOverTime(HitsplatID.DAMAGE_ME));
	}

	@Test
	public void aScytheSwingIsNotWhatHitYou()
	{
		assertTrue(IncomingDamage.isWeaponSwing(SpotanimID.DRAGON_HALBERD_SPECIAL_NORTH_RED));
		assertTrue(IncomingDamage.isWeaponSwing(SpotanimID.VFX_NOXIOUS_HALBERD_SPEC));
		assertFalse(IncomingDamage.isWeaponSwing(SpotanimID.VFX_OCELLUS_P1_FLOOR_CRACK_02_END));
	}

	/** Where a scythe swings is where its player stands, who may be a teammate. */
	@Test
	public void weaponSwingsAreNotInTheTimeline() throws Exception
	{
		FakeGame game = new FakeGame();
		game.login();
		FakeGame.Monster boss = new FakeGame.Monster(12223, "Vardorvis", 1);
		game.attack(boss);
		game.ticks(1);
		game.hit(boss, 40);
		game.effect(SpotanimID.DRAGON_HALBERD_SPECIAL_NORTH_RED);
		game.effect(SpotanimID.VFX_VARDORVIS_SPIKE_COMBINED);
		game.ticks(3);
		game.die(boss);
		game.ticks(30);

		List<Integer> effects = new ArrayList<>();
		for (TimelineEvent event : game.kills.get(0).getTimeline())
		{
			if (TimelineEvent.EFFECT.equals(event.getType()))
			{
				effects.add(event.getGraphic());
			}
		}
		assertEquals(Collections.singletonList(SpotanimID.VFX_VARDORVIS_SPIKE_COMBINED), effects);
	}

	@Test
	public void healsAndOtherPlayersHitsAreNotDamageTaken()
	{
		assertNull(IncomingDamage.kind(HitsplatID.HEAL));
		assertNull(IncomingDamage.kind(HitsplatID.DAMAGE_OTHER));
	}
}
