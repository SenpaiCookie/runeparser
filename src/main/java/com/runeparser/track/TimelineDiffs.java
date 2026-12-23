package com.runeparser.track;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntFunction;
import java.util.function.IntPredicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.runelite.api.EquipmentInventorySlot;
import net.runelite.client.util.Text;

/**
 * Turns before/after item states into timeline events. No client access, so it can be tested.
 */
public final class TimelineDiffs
{
	/** "Super combat potion(3)" -> "Super combat potion". */
	private static final Pattern DOSE = Pattern.compile("^(.+?)\\s*\\(\\d\\)$");
	private static final Map<Integer, String> SLOT_NAMES = new HashMap<>();

	static
	{
		for (EquipmentInventorySlot slot : EquipmentInventorySlot.values())
		{
			SLOT_NAMES.put(slot.getSlotIdx(), Text.titleCase(slot));
		}
	}

	private TimelineDiffs()
	{
	}

	public static String slotName(int slotIndex)
	{
		return SLOT_NAMES.getOrDefault(slotIndex, "Slot " + slotIndex);
	}

	/**
	 * One event per slot whose item changed. Item ids are -1 for an empty slot.
	 */
	public static List<TimelineEvent> equipmentChanges(int tick, int[] before, int[] after, IntFunction<String> names)
	{
		List<TimelineEvent> events = new ArrayList<>();
		int slots = Math.max(before.length, after.length);
		for (int i = 0; i < slots; i++)
		{
			int was = i < before.length ? before[i] : -1;
			int now = i < after.length ? after[i] : -1;
			if (was != now)
			{
				TimelineEvent event = TimelineEvent.equip(tick, slotName(i),
					was < 0 ? null : names.apply(was), now < 0 ? null : names.apply(now));
				event.setFromId(was < 0 ? null : was);
				event.setToId(now < 0 ? null : now);
				events.add(event);
			}
		}
		return events;
	}

	/**
	 * Works out what was eaten or drunk on one tick from the inventory items that went away.
	 *
	 * @param removed      item id -> how many left the inventory this tick
	 * @param equippedIds  items put on this tick (those left the inventory because of a gear switch)
	 * @param stackable    stackable items (runes, darts, teleport tabs) are ignored
	 */
	public static List<TimelineEvent> consumption(int tick, Map<Integer, Integer> removed, Set<Integer> equippedIds,
		IntFunction<String> names, IntPredicate stackable)
	{
		List<TimelineEvent> events = new ArrayList<>();
		for (Map.Entry<Integer, Integer> entry : removed.entrySet())
		{
			int id = entry.getKey();
			if (equippedIds.contains(id) || stackable.test(id))
			{
				continue;
			}
			String name = names.apply(id);
			Matcher dose = DOSE.matcher(name);
			boolean potion = dose.matches();
			String item = potion ? dose.group(1) : name;
			for (int i = 0; i < Math.min(entry.getValue(), 4); i++)
			{
				events.add(TimelineEvent.consume(tick, item, potion ? "potion" : "item"));
			}
		}
		return events;
	}

	/** Item id -> count, for comparing two inventory states. */
	public static Map<Integer, Integer> counts(int[] ids, int[] quantities)
	{
		Map<Integer, Integer> counts = new HashMap<>();
		for (int i = 0; i < ids.length; i++)
		{
			if (ids[i] >= 0)
			{
				counts.merge(ids[i], Math.max(1, quantities[i]), Integer::sum);
			}
		}
		return counts;
	}

	/** Adds how much of each item went down from before to after into {@code into}. */
	public static void addDecreases(Map<Integer, Integer> before, Map<Integer, Integer> after, Map<Integer, Integer> into)
	{
		for (Map.Entry<Integer, Integer> entry : before.entrySet())
		{
			int now = after.getOrDefault(entry.getKey(), 0);
			if (now < entry.getValue())
			{
				into.merge(entry.getKey(), entry.getValue() - now, Integer::sum);
			}
		}
	}
}
