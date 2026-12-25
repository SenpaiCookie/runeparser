package com.runeparser.track;

import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import net.runelite.api.coords.WorldPoint;
import org.junit.Before;
import org.junit.Test;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class LeadInTest
{
	private FakeGame game;
	private FakeGame.Monster graardor;

	@Before
	public void setUp() throws Exception
	{
		game = new FakeGame();
		game.login();
		game.swing = -1;
		graardor = new FakeGame.Monster(2215, "General Graardor", 7);
		graardor.at = new WorldPoint(3200, 3204, 0);
	}

	private void walk(int fromY, int steps)
	{
		for (int i = 0; i < steps; i++)
		{
			game.here = new WorldPoint(3200, fromY + i, 0);
			game.ticks(1);
		}
	}

	private KillRecord fight()
	{
		game.swing = FakeGame.HUMAN_ATTACK;
		game.attack(graardor);
		game.ticks(1);
		game.hit(graardor, 20);
		game.ticks(4);
		game.die(graardor);
		game.ticks(12);
		return game.kills.get(game.kills.size() - 1);
	}

	private static List<LookEvent> placesOf(KillRecord kill, Integer index)
	{
		return kill.getLooks().stream().filter(look -> Objects.equals(look.getIndex(), index) && look.getAt() != null).collect(Collectors.toList());
	}

	@Test
	public void theLastTicksBeforeTheFirstHitAreKept()
	{
		game.tracker.onNpcSpawned(graardor.npc);
		walk(3170, 30);
		KillRecord kill = fight();

		List<LookEvent> me = placesOf(kill, null);
		assertTrue("Where you were when it starts is known", me.get(0).getTick() <= -LookEvent.LEAD_IN);
		assertTrue("But not much more than that is kept", me.get(1).getTick() >= -LookEvent.LEAD_IN - 2);
		LookEvent last = me.get(me.size() - 1);
		assertArrayEquals(new int[]{3200, 3199, 1}, last.getAt());
		assertEquals("You stood still on the last tick", -2, last.getTick());
		assertNotNull("What you wore is known from the start", me.get(0).getEquipment());
		List<LookEvent> boss = placesOf(kill, 7);
		assertEquals("It never moved", 1, boss.size());
		assertArrayEquals(new int[]{3200, 3204, 1}, boss.get(0).getAt());
		assertEquals(2215, (int) boss.get(0).getNpc());
		assertTrue("In the order it happened", isInOrder(kill, null) && isInOrder(kill, 7));
		assertTrue("The timeline still starts with the fight", kill.getTimeline().stream().allMatch(event -> event.getTick() >= -1));
	}

	private static boolean isInOrder(KillRecord kill, Integer index)
	{
		int before = Integer.MIN_VALUE;
		for (LookEvent look : kill.getLooks())
		{
			if (Objects.equals(look.getIndex(), index))
			{
				if (look.getTick() < before)
				{
					return false;
				}
				before = look.getTick();
			}
		}
		return true;
	}

	@Test
	public void theFightGoesOnFromIt()
	{
		game.tracker.onNpcSpawned(graardor.npc);
		walk(3185, 15);
		graardor.animation = 7018;
		game.tracker.onAnimationChanged(graardor.npc);
		game.ticks(1);
		KillRecord kill = fight();
		assertEquals("The same attack isn't seen twice", 1,
			kill.getLooks().stream().filter(look -> Objects.equals(look.getAnimation(), 7018)).count());
		assertEquals("Nor is what you wore", 1, kill.getLooks().stream().filter(look -> look.getEquipment() != null).count());
	}

	@Test
	public void itStartsWhereYouCameIn()
	{
		game.tracker.onNpcSpawned(graardor.npc);
		walk(2000, 15);
		walk(3195, 5);
		List<LookEvent> me = placesOf(fight(), null);
		assertArrayEquals(new int[]{3200, 3195, 1}, me.get(0).getAt());
		assertEquals(-6, me.get(0).getTick());
	}

	@Test
	public void onlyWhoIsInTheFight()
	{
		FakeGame.Monster zilyana = new FakeGame.Monster(2205, "Commander Zilyana", 9);
		game.tracker.onNpcSpawned(zilyana.npc);
		game.tracker.onNpcSpawned(graardor.npc);
		game.ticks(15);
		KillRecord kill = fight();
		assertFalse(placesOf(kill, 7).isEmpty());
		assertTrue(kill.getLooks().stream().noneMatch(look -> Objects.equals(look.getIndex(), 9)));
	}

	@Test
	public void theNextOneWithTheSameIndexIsAnotherOne()
	{
		game.tracker.onNpcSpawned(graardor.npc);
		game.ticks(3);
		game.tracker.onNpcDespawned(graardor.npc);
		graardor = new FakeGame.Monster(2215, "General Graardor", 7);
		graardor.at = new WorldPoint(3202, 3206, 0);
		game.tracker.onNpcSpawned(graardor.npc);
		game.ticks(2);
		List<LookEvent> boss = placesOf(fight(), 7);
		assertEquals(1, boss.size());
		assertArrayEquals(new int[]{3202, 3206, 1}, boss.get(0).getAt());
	}

	@Test
	public void eachFightHasItsOwn()
	{
		game.tracker.onNpcSpawned(graardor.npc);
		walk(3185, 15);
		fight();
		graardor = new FakeGame.Monster(2215, "General Graardor", 7);
		graardor.at = new WorldPoint(3200, 3205, 0);
		game.tracker.onNpcSpawned(graardor.npc);
		game.swing = -1;
		game.ticks(3);
		KillRecord second = fight();
		assertTrue(second.getLooks().stream().allMatch(look -> look.getTick() >= -LookEvent.LEAD_IN - 6));
		assertArrayEquals(new int[]{3200, 3205, 1}, placesOf(second, 7).get(0).getAt());
	}

	@Test
	public void notInTheWilderness()
	{
		FakeGame.Monster callisto = new FakeGame.Monster(6609, "Callisto", 8);
		game.tracker.onNpcSpawned(callisto.npc);
		game.ticks(12);
		game.swing = FakeGame.HUMAN_ATTACK;
		game.attack(callisto);
		game.ticks(1);
		game.hit(callisto, 20);
		game.ticks(3);
		game.die(callisto);
		game.ticks(12);
		assertTrue(game.kills.get(0).getLooks().isEmpty());
	}
}
