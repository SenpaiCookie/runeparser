package com.runeparser.track;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.function.IntFunction;
import org.junit.Test;

public class TimelineDiffsTest
{
	private static final int TWISTED_BOW = 1;
	private static final int DRAGON_WARHAMMER = 2;
	private static final int SHIELD = 3;
	private static final int SHARK = 10;
	private static final int DIVINE_RANGING_4 = 11;
	private static final int BLOOD_RUNE = 12;

	private static final Map<Integer, String> NAMES = new HashMap<>();

	static
	{
		NAMES.put(TWISTED_BOW, "Twisted bow");
		NAMES.put(DRAGON_WARHAMMER, "Dragon warhammer");
		NAMES.put(SHIELD, "Avernic defender");
		NAMES.put(SHARK, "Shark");
		NAMES.put(DIVINE_RANGING_4, "Divine ranging potion(4)");
		NAMES.put(BLOOD_RUNE, "Blood rune");
	}

	private static final IntFunction<String> NAME = NAMES::get;

	private static int[] worn(int weapon, int shield)
	{
		int[] slots = new int[14];
		java.util.Arrays.fill(slots, -1);
		slots[3] = weapon;
		slots[5] = shield;
		return slots;
	}

	@Test
	public void weaponSwitchIsOneEventPerSlot()
	{
		// Twisted bow (two-handed) to warhammer + defender: weapon changes and shield goes on
		List<TimelineEvent> events = TimelineDiffs.equipmentChanges(40, worn(TWISTED_BOW, -1),
			worn(DRAGON_WARHAMMER, SHIELD), NAME);

		assertEquals(2, events.size());
		TimelineEvent weapon = events.get(0);
		assertEquals(TimelineEvent.EQUIP, weapon.getType());
		assertEquals(40, weapon.getTick());
		assertEquals("Weapon", weapon.getSlot());
		assertEquals("Twisted bow", weapon.getFrom());
		assertEquals("Dragon warhammer", weapon.getTo());

		TimelineEvent shield = events.get(1);
		assertEquals("Shield", shield.getSlot());
		assertNull(shield.getFrom());
		assertEquals("Avernic defender", shield.getTo());
	}

	@Test
	public void noChangeNoEvents()
	{
		assertTrue(TimelineDiffs.equipmentChanges(1, worn(TWISTED_BOW, -1), worn(TWISTED_BOW, -1), NAME).isEmpty());
	}

	@Test
	public void foodAndPotionsAreSupplies()
	{
		Map<Integer, Integer> removed = new HashMap<>();
		removed.put(SHARK, 2);
		removed.put(DIVINE_RANGING_4, 1);

		List<TimelineEvent> events = TimelineDiffs.consumption(7, removed, Collections.emptySet(), NAME, id -> false);

		assertEquals(3, events.size());
		long sharks = events.stream().filter(e -> "Shark".equals(e.getItem()) && "item".equals(e.getKind())).count();
		long potions = events.stream().filter(e -> "Divine ranging potion".equals(e.getItem()) && "potion".equals(e.getKind())).count();
		assertEquals(2, sharks);
		assertEquals(1, potions);
		assertTrue(events.stream().allMatch(e -> e.getTick() == 7));
	}

	@Test
	public void switchedGearAndStackablesAreNotSupplies()
	{
		Map<Integer, Integer> removed = new HashMap<>();
		removed.put(DRAGON_WARHAMMER, 1); // moved from the inventory to the weapon slot
		removed.put(BLOOD_RUNE, 4); // spent on a spell
		HashSet<Integer> equipped = new HashSet<>(Collections.singletonList(DRAGON_WARHAMMER));

		assertTrue(TimelineDiffs.consumption(7, removed, equipped, NAME, id -> id == BLOOD_RUNE).isEmpty());
	}

	@Test
	public void countsAndDecreases()
	{
		Map<Integer, Integer> before = TimelineDiffs.counts(new int[]{SHARK, SHARK, BLOOD_RUNE, -1}, new int[]{1, 1, 500, 0});
		Map<Integer, Integer> after = TimelineDiffs.counts(new int[]{SHARK, -1, BLOOD_RUNE, -1}, new int[]{1, 0, 496, 0});
		assertEquals(Integer.valueOf(2), before.get(SHARK));

		Map<Integer, Integer> decreases = new HashMap<>();
		TimelineDiffs.addDecreases(before, after, decreases);
		assertEquals(Integer.valueOf(1), decreases.get(SHARK));
		assertEquals(Integer.valueOf(4), decreases.get(BLOOD_RUNE));
	}
}
