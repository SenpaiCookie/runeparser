package com.runeparser.track;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import lombok.Data;
import lombok.Value;

/**
 * What you or an NPC in the fight looked like and did from a tick on, for the 3D replay. Only what changed is set;
 * the rest stays null. It's kept on this computer: these events aren't part of the timeline, so they're never uploaded.
 */
@Data
public class LookEvent
{
	/** How many ticks before the fight are kept. */
	public static final int LEAD_IN = 10;
	/** {@link #target}: facing nobody. */
	public static final int NOBODY = -1;
	/** {@link #target}: facing you. */
	public static final int YOU = -2;

	private int tick;
	/** The NPC's index in the scene; null when it's you. */
	private Integer index;
	/** The NPC id it has; for you the NPC you're turned into, or -1 once you're yourself again. */
	private Integer npc;
	/** The animations for standing, walking and running. */
	private Integer stand;
	private Integer walk;
	private Integer run;
	/** The animation that started, or -1 when it's over. */
	private Integer animation;
	/** The index of the NPC it faces, {@link #YOU} or {@link #NOBODY}. */
	private Integer target;
	/** Which way it's turned when that isn't towards a target, in 16ths of a turn: 0 is south, 4 west, 8 north. */
	private Integer facing;

	/* What you wear, the way the game keeps it: body parts and items by slot, and the colours of hair and skin */
	private int[] equipment;
	private int[] colors;
	private Boolean female;

	/** The glows that started on it, such as a spell that hits: for each the graphic's id and how high it is. */
	private int[] glows;
	/**
	 * Where it stood, and how many tiles wide it is. Only before the fight: from then on the timeline has it.
	 */
	private int[] at;
	/** The room you're in from here on. */
	private Place place;

	/* Only for you */
	/** The world tile you clicked and are on your way to; empty once you aren't going anywhere. */
	private int[] going;
	/** Special attack energy, 0-100. */
	private Integer energy;
	/** The inventory slots that changed. */
	private List<Slot> inventory;

	/** What is in an inventory slot. */
	@Value
	public static class Slot
	{
		int slot;
		/** -1 for nothing. */
		int id;
		int amount;
		String name;
	}

	/** A room, and the world tile of its south-west corner this time. */
	@Value
	public static class Place
	{
		/** The name its {@link Scenery} is kept under. */
		String room;
		int x;
		int y;
	}

	static LookEvent of(int tick, Integer index)
	{
		LookEvent event = new LookEvent();
		event.tick = tick;
		event.index = index;
		return event;
	}

	/** Everything as it is with this change, given how it was before. */
	public LookEvent after(LookEvent before)
	{
		LookEvent old = before == null ? new LookEvent() : before;
		LookEvent whole = of(tick, index);
		whole.npc = npc != null ? npc : old.npc;
		whole.stand = stand != null ? stand : old.stand;
		whole.walk = walk != null ? walk : old.walk;
		whole.run = run != null ? run : old.run;
		whole.target = target != null ? target : old.target;
		whole.facing = facing != null ? facing : old.facing;
		whole.equipment = equipment != null ? equipment : old.equipment;
		whole.colors = colors != null ? colors : old.colors;
		whole.female = female != null ? female : old.female;
		whole.at = at != null ? at : old.at;
		whole.going = going != null ? going : old.going;
		whole.energy = energy != null ? energy : old.energy;
		whole.inventory = with(old.inventory, inventory);
		// Only on the event where it starts, so the view can count from there
		whole.animation = animation;
		return whole;
	}

	private static List<Slot> with(List<Slot> all, List<Slot> changed)
	{
		if (all == null || changed == null)
		{
			return changed == null ? all : changed;
		}
		TreeMap<Integer, Slot> bySlot = new TreeMap<>();
		all.forEach(slot -> bySlot.put(slot.getSlot(), slot));
		changed.forEach(slot -> bySlot.put(slot.getSlot(), slot));
		return new ArrayList<>(bySlot.values());
	}
}
