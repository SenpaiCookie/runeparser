package com.runeparser.track;

import com.google.gson.Gson;
import com.runeparser.rank.KillReport;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import net.runelite.api.ActorSpotAnim;
import net.runelite.api.gameval.VarPlayerID;
import org.junit.Before;
import org.junit.Test;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class LookRecorderTest
{
	private static final int CAPE = 2048 + 24224;

	private FakeGame game;
	private FakeGame.Monster graardor;

	@Before
	public void setUp() throws Exception
	{
		game = new FakeGame();
		game.login();
		graardor = new FakeGame.Monster(2215, "General Graardor", 7);
	}

	private KillRecord finish()
	{
		game.die(graardor);
		game.ticks(12);
		return game.kills.get(0);
	}

	private static List<LookEvent> looksOf(KillRecord kill, Integer index)
	{
		return kill.getLooks().stream().filter(look -> Objects.equals(look.getIndex(), index)).collect(Collectors.toList());
	}

	@Test
	public void aFightKeepsWhatEveryoneLookedLike()
	{
		game.attack(graardor);
		game.ticks(1);
		game.hit(graardor, 20);
		game.ticks(3);
		// The game changes the same array when you put something on
		game.wearing[1] = CAPE;
		graardor.id = 2216;
		game.attackedBy(graardor, 7018);
		game.ticks(2);
		// The same attack again is another attack
		game.attackedBy(graardor, 7018);
		game.ticks(2);
		graardor.animation = -1;
		graardor.attacking = null;
		graardor.turned = 1024;
		game.ticks(3);
		KillRecord kill = finish();

		List<LookEvent> me = looksOf(kill, null);
		assertEquals("Ticks count from the first hitsplat", 0, me.get(0).getTick());
		assertArrayEquals(new int[]{2048 + 30750, 0, 256 + 18}, me.get(0).getEquipment());
		assertArrayEquals(new int[]{1, 2, 3, 4, 5}, me.get(0).getColors());
		assertEquals("Facing the boss", 7, (int) me.get(0).getTarget());
		List<int[]> later = me.stream().skip(1).map(LookEvent::getEquipment).filter(Objects::nonNull).collect(Collectors.toList());
		assertEquals("Only again when it changes", 1, later.size());
		assertEquals(CAPE, later.get(0)[1]);

		List<LookEvent> boss = looksOf(kill, 7);
		assertEquals(2215, (int) boss.get(0).getNpc());
		assertEquals(LookEvent.NOBODY, (int) boss.get(0).getTarget());
		assertTrue("It turned into another one", boss.stream().anyMatch(look -> Objects.equals(look.getNpc(), 2216)));
		assertTrue(boss.stream().anyMatch(look -> Objects.equals(look.getTarget(), LookEvent.YOU)));
		assertEquals(2, boss.stream().filter(look -> Objects.equals(look.getAnimation(), 7018)).count());
		assertTrue("North is half a turn", boss.stream().anyMatch(look -> Objects.equals(look.getFacing(), 8)));
	}

	@Test
	public void aGlowIsKeptWhenItStarts()
	{
		game.attack(graardor);
		game.ticks(1);
		game.hit(graardor, 20);
		game.ticks(2);
		graardor.glows.add(glow(1500, 900));
		game.ticks(3);
		graardor.glows.clear();
		graardor.glows.add(glow(1500, 990));
		game.ticks(3);
		List<int[]> glows = looksOf(finish(), 7).stream().map(LookEvent::getGlows).filter(Objects::nonNull).collect(Collectors.toList());
		assertEquals("Not again while it goes on, but again when it's another one", 2, glows.size());
		assertArrayEquals(new int[]{1500, 96}, glows.get(0));
	}

	private static ActorSpotAnim glow(int id, int startCycle)
	{
		return FakeGame.fake(ActorSpotAnim.class, asked ->
			"getId".equals(asked) ? id : "getHeight".equals(asked) ? (Object) 96 : "getStartCycle".equals(asked) ? (Object) startCycle : null);
	}

	@Test
	public void whereYouGoAndWhatYouCarryIsKept()
	{
		game.carrying = new int[]{385, 1, 995, 100};
		game.varps.put(VarPlayerID.SA_ENERGY, 500);
		game.attack(graardor);
		game.ticks(1);
		game.hit(graardor, 20);
		game.ticks(2);
		game.going = new int[]{52, 53};
		game.carrying = new int[]{-1, 0, 995, 100};
		game.ticks(2);
		game.going = null;
		game.ticks(2);
		List<LookEvent> me = looksOf(finish(), null);

		assertEquals("Every slot at first, so also the empty ones", 28, me.get(0).getInventory().size());
		assertEquals("Item 995", me.get(0).getInventory().get(1).getName());
		assertEquals(100, me.get(0).getInventory().get(1).getAmount());
		List<LookEvent.Slot> eaten = me.stream().skip(1).map(LookEvent::getInventory).filter(Objects::nonNull).findFirst().get();
		assertEquals("Then only what changed", 1, eaten.size());
		assertEquals(-1, eaten.get(0).getId());

		List<int[]> going = me.stream().map(LookEvent::getGoing).filter(Objects::nonNull).collect(Collectors.toList());
		assertEquals("Once when you click, and once when you're there", 2, going.size());
		assertArrayEquals(new int[]{3202, 3202}, going.get(0));
		assertEquals(0, going.get(1).length);
		assertEquals(50, (int) me.get(0).getEnergy());
	}

	@Test
	public void whatEveryoneLookedLikeIsNeverUploaded()
	{
		game.going = new int[]{52, 53};
		game.attack(graardor);
		game.ticks(1);
		game.hit(graardor, 20);
		game.ticks(3);
		KillRecord kill = finish();
		assertFalse(kill.getLooks().isEmpty());
		String upload = new Gson().toJson(KillReport.from(kill, "id", "test", true));
		String saved = new Gson().toJson(kill);
		for (String part : new String[]{"looks", "equipment", "colors", "female", "facing", "going", "energy"})
		{
			assertFalse(part, upload.contains("\"" + part + "\""));
			assertFalse(part, saved.contains("\"" + part + "\""));
		}
	}

	@Test
	public void nothingIsKeptInTheWilderness()
	{
		FakeGame.Monster callisto = new FakeGame.Monster(6609, "Callisto", 8);
		game.attack(callisto);
		game.ticks(1);
		game.hit(callisto, 20);
		game.ticks(3);
		game.die(callisto);
		game.ticks(12);
		assertTrue(game.kills.get(0).getLooks().isEmpty());
	}
}
