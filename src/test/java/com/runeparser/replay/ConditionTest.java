package com.runeparser.replay;

import com.runeparser.track.LookEvent;
import com.runeparser.track.TimelineEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.Before;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class ConditionTest
{
	private final List<TimelineEvent> events = new ArrayList<>();
	private final List<LookEvent> looks = new ArrayList<>();
	private TimelineEvent gear;

	@Before
	public void setUp()
	{
		gear = TimelineEvent.gear(0, Map.of("Weapon", "Abyssal whip", "Shield", "Dragon defender"), Collections.singletonList("Piety"));
		gear.setItemIds(Map.of("Weapon", 4151, "Shield", 12954));
		gear.setLevels(Map.of("Hitpoints", 99, "Prayer", 80, "Strength", 118, "Magic", 99));
		gear.setBaseLevels(Map.of("Hitpoints", 99, "Prayer", 95, "Strength", 99, "Magic", 99));
		gear.setThrall(false);
		events.add(gear);
	}

	private Condition condition()
	{
		return new Condition(events, looks);
	}

	private void carry(Object... idsAndNames)
	{
		List<TimelineEvent.InventorySlot> slots = new ArrayList<>();
		for (int i = 0; i < idsAndNames.length; i += 2)
		{
			slots.add(idsAndNames[i] == null ? null : new TimelineEvent.InventorySlot((Integer) idsAndNames[i], 1, (String) idsAndNames[i + 1]));
		}
		gear.setInventory(slots);
	}

	private static List<String> names(Condition.Item[] items)
	{
		return Arrays.stream(items).map(item -> item.name).collect(Collectors.toList());
	}

	@Test
	public void levelsAndPrayersOfEveryTick()
	{
		events.add(TimelineEvent.prayer(3, "Protect From Magic", true));
		events.add(TimelineEvent.level(5, "Hitpoints", 82, 99));
		events.add(TimelineEvent.prayer(6, "Protect From Magic", false));
		events.add(TimelineEvent.thrall(7, true));
		Condition you = condition();
		assertTrue(you.isBefore(-1));
		assertFalse(you.isBefore(0));
		assertEquals(99, you.levelAt("Hitpoints", 4.9).level);
		assertEquals(82, you.levelAt("Hitpoints", 5).level);
		assertEquals("Before the fight you had what you started with", 80, you.levelAt("Prayer", -5).level);
		assertEquals(95, you.levelAt("Prayer", 9).base);
		assertNull(you.levelAt("Slayer", 3));
		assertEquals("Only what isn't normal, and your bars say the rest", Collections.singleton("Strength"), you.boostsAt(2).keySet());
		assertNull(you.protectionAt(2));
		assertEquals("Protect From Magic", you.protectionAt(3));
		assertNull(you.protectionAt(6));
		assertEquals(Collections.singleton("Piety"), you.prayersAt(6));
		assertFalse(you.hasThrall(6.5));
		assertTrue(you.hasThrall(7));
		assertNull("Not recorded back then", you.energyAt(3));
	}

	@Test
	public void whatYouWoreChanges()
	{
		TimelineEvent claws = TimelineEvent.equip(4, "Weapon", "Abyssal whip", "Dragon claws");
		claws.setFromId(4151);
		claws.setToId(13652);
		events.add(claws);
		events.add(TimelineEvent.equip(4, "Shield", "Dragon defender", null));
		Condition you = condition();
		assertEquals(4151, (int) you.weaponAt(3.9));
		assertEquals(13652, (int) you.weaponAt(4));
		assertEquals("Dragon defender", you.wornAt(3).get("Shield").name);
		assertTrue(you.wornAt(4).get("Shield").isNothing());
		assertEquals("So it lights up", 4, you.wornAt(9).get("Weapon").since);
	}

	@Test
	public void anOldKillsInventoryIsWorkedOut()
	{
		carry(13652, "Dragon claws", null, null, 385, "Shark", 385, "Shark", 2434, "Prayer potion(4)", 139, "Prayer potion(3)", 143, "Prayer potion(1)");
		TimelineEvent claws = TimelineEvent.equip(2, "Weapon", "Abyssal whip", "Dragon claws");
		claws.setFromId(4151);
		events.add(claws);
		events.add(TimelineEvent.equip(2, "Shield", "Dragon defender", null));
		events.add(TimelineEvent.consume(4, "Shark", "food"));
		events.add(TimelineEvent.consume(6, "Prayer potion", "potion"));
		events.add(TimelineEvent.consume(9, "Prayer potion", "potion"));
		events.add(TimelineEvent.consume(9, "Something else", "food"));
		Condition you = condition();
		assertFalse(you.isInventoryExact());
		assertEquals("What you took off goes where there's room", Arrays.asList("Abyssal whip", "Dragon defender", "Shark", "Shark", "Prayer potion(4)",
			"Prayer potion(3)", "Prayer potion(1)"), names(you.inventoryAt(3)));
		assertNull("One less to eat", you.inventoryAt(4)[2].name);
		assertEquals("Shark", you.inventoryAt(4)[3].name);
		assertNull("The nearly empty one first", you.inventoryAt(6)[6].name);
		Condition.Item potion = you.inventoryAt(9)[5];
		assertEquals("Prayer potion(2)", potion.name);
		assertEquals(9, potion.since);
		assertEquals("Before the fight it's what you came with", "Dragon claws", you.inventoryAt(-3)[0].name);
	}

	@Test
	public void aRecordedInventoryIsUsedAsItIs()
	{
		carry(385, "Shark");
		LookEvent start = new LookEvent();
		start.setEnergy(100);
		start.setInventory(Arrays.asList(new LookEvent.Slot(0, 385, 1, "Shark"), new LookEvent.Slot(1, 995, 500, "Coins")));
		LookEvent next = new LookEvent();
		next.setTick(3);
		next.setEnergy(50);
		next.setInventory(Collections.singletonList(new LookEvent.Slot(0, -1, 0, null)));
		LookEvent whole = next.after(start);
		looks.add(start);
		looks.add(whole);
		LookEvent same = new LookEvent();
		same.setTick(5);
		looks.add(same.after(whole));
		Condition you = condition();
		assertTrue(you.isInventoryExact());
		assertEquals(Arrays.asList("Shark", "Coins"), names(you.inventoryAt(2)));
		assertEquals(Arrays.asList(null, "Coins"), names(you.inventoryAt(3)));
		assertSame("Nothing changed after that", you.inventoryAt(3), you.inventoryAt(8));
		assertEquals("Only what changed lights up", Condition.ALWAYS, you.inventoryAt(3)[1].since);
		assertEquals(3, you.inventoryAt(3)[0].since);
		assertEquals(100, (int) you.energyAt(2));
		assertEquals(50, (int) you.energyAt(4));
	}

	@Test
	public void nothingIsMadeUp()
	{
		Condition you = new Condition(Collections.emptyList(), Collections.emptyList());
		assertNull(you.inventoryAt(3));
		assertNull(you.wornAt(3));
		assertNull(you.weaponAt(3));
		assertNull(you.levelAt("Hitpoints", 3));
		assertTrue(you.boostsAt(3).isEmpty());
		assertTrue(you.prayersAt(3).isEmpty());
	}
}
