package com.runeparser.replay;

import com.runeparser.track.LookEvent;
import com.runeparser.track.TimelineEvent;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** How you were doing on every tick of a fight: your levels and prayers, what you wore and what you carried. */
final class Condition
{
	static final String HITPOINTS = "Hitpoints";
	static final String PRAYER = "Prayer";
	private static final String WEAPON = "Weapon";
	private static final Set<String> PROTECTION = Set.of("Protect From Melee", "Protect From Missiles", "Protect From Magic");
	private static final Pattern DOSES = Pattern.compile("(.+)\\((\\d)\\)");

	/** For what you came with. */
	static final int ALWAYS = Integer.MIN_VALUE / 2;

	/** An item in a slot. */
	static final class Item
	{
		/** -1 when it isn't known, or the slot is empty. */
		final int id;
		final int amount;
		/** Null when the slot is empty. */
		final String name;
		/** The tick it came there, or {@link #ALWAYS}. */
		final int since;

		Item(int id, int amount, String name, int since)
		{
			this.id = id;
			this.amount = amount;
			this.name = name;
			this.since = since;
		}

		static Item nothing(int since)
		{
			return new Item(-1, 0, null, since);
		}

		boolean isNothing()
		{
			return name == null;
		}
	}

	static final class Level
	{
		final int level;
		final int base;

		Level(int level, int base)
		{
			this.level = level;
			this.base = base;
		}
	}

	private final TreeMap<Integer, Set<String>> prayers = new TreeMap<>();
	private final Map<String, TreeMap<Integer, Level>> levels = new LinkedHashMap<>();
	private final TreeMap<Integer, Integer> energy = new TreeMap<>();
	private final TreeMap<Integer, Boolean> thrall = new TreeMap<>();
	private final TreeMap<Integer, Map<String, Item>> worn = new TreeMap<>();
	private final TreeMap<Integer, Item[]> inventory = new TreeMap<>();
	/** Whether the inventory was recorded all along. For older kills it's worked out from what you used and put on. */
	private boolean exact;

	/**
	 * @param events the timeline, in order
	 * @param looks yours, each with everything filled in
	 */
	Condition(List<TimelineEvent> events, List<LookEvent> looks)
	{
		Set<String> praying = new LinkedHashSet<>();
		for (TimelineEvent event : events)
		{
			add(event, praying);
		}
		addRecorded(looks);
		if (!exact)
		{
			workOutInventory(events);
		}
	}

	private void add(TimelineEvent event, Set<String> praying)
	{
		int tick = event.getTick();
		switch (event.getType())
		{
			case TimelineEvent.GEAR:
				if (event.getPrayers() != null)
				{
					praying.addAll(event.getPrayers());
				}
				prayers.put(tick, new LinkedHashSet<>(praying));
				if (event.getLevels() != null)
				{
					Map<String, Integer> base = event.getBaseLevels() == null ? Collections.emptyMap() : event.getBaseLevels();
					event.getLevels().forEach((skill, level) -> addLevel(tick, skill, level, base.getOrDefault(skill, level)));
				}
				if (event.getThrall() != null)
				{
					thrall.put(tick, event.getThrall());
				}
				if (event.getItems() != null)
				{
					Map<String, Item> all = new HashMap<>();
					Map<String, Integer> ids = event.getItemIds() == null ? Collections.emptyMap() : event.getItemIds();
					event.getItems().forEach((slot, name) -> all.put(slot, new Item(ids.getOrDefault(slot, -1), 1, name, ALWAYS)));
					worn.put(tick, all);
				}
				break;
			case TimelineEvent.EQUIP:
				Map<String, Item> all = worn.isEmpty() ? new HashMap<>() : new HashMap<>(worn.lastEntry().getValue());
				all.put(event.getSlot(), event.getTo() == null ? Item.nothing(tick)
					: new Item(event.getToId() == null ? -1 : event.getToId(), 1, event.getTo(), tick));
				worn.put(tick, all);
				break;
			case TimelineEvent.PRAYER:
				if (Boolean.TRUE.equals(event.getOn()))
				{
					praying.add(event.getPrayer());
				}
				else
				{
					praying.remove(event.getPrayer());
				}
				prayers.put(tick, new LinkedHashSet<>(praying));
				break;
			case TimelineEvent.LEVEL:
				addLevel(tick, event.getSkill(), event.getLevel(), event.getBase());
				break;
			case TimelineEvent.THRALL:
				thrall.put(tick, Boolean.TRUE.equals(event.getOn()));
				break;
			default:
				break;
		}
	}

	private void addLevel(int tick, String skill, Integer level, Integer base)
	{
		if (skill != null && level != null)
		{
			levels.computeIfAbsent(skill, key -> new TreeMap<>()).put(tick, new Level(level, base == null ? level : base));
		}
	}

	private void addRecorded(List<LookEvent> looks)
	{
		List<LookEvent.Slot> before = null;
		for (LookEvent look : looks)
		{
			if (look.getEnergy() != null)
			{
				energy.put(look.getTick(), look.getEnergy());
			}
			if (look.getInventory() == null || look.getInventory() == before)
			{
				continue;
			}
			before = look.getInventory();
			exact = true;
			Item[] last = inventory.isEmpty() ? new Item[0] : inventory.lastEntry().getValue();
			int since = inventory.isEmpty() ? ALWAYS : look.getTick();
			int slots = before.stream().mapToInt(slot -> slot.getSlot() + 1).max().orElse(0);
			Item[] now = new Item[slots];
			for (int i = 0; i < slots; i++)
			{
				now[i] = i < last.length ? last[i] : Item.nothing(since);
			}
			for (LookEvent.Slot slot : before)
			{
				Item old = now[slot.getSlot()];
				int id = slot.getName() == null ? -1 : slot.getId();
				if (old.id != id || old.amount != slot.getAmount())
				{
					now[slot.getSlot()] = id < 0 ? Item.nothing(since) : new Item(id, slot.getAmount(), slot.getName(), since);
				}
			}
			inventory.put(look.getTick(), now);
		}
	}

	/** What you started with, and from there what you put on, ate and drank. Only which potion of several isn't certain. */
	private void workOutInventory(List<TimelineEvent> events)
	{
		Map<String, Integer> ids = new HashMap<>();
		Item[] now = null;
		for (TimelineEvent event : events)
		{
			int tick = event.getTick();
			if (now == null)
			{
				if (TimelineEvent.GEAR.equals(event.getType()) && event.getInventory() != null)
				{
					now = event.getInventory().stream().map(slot -> slot == null ? Item.nothing(ALWAYS)
						: new Item(slot.getId(), slot.getQty(), slot.getName(), ALWAYS)).toArray(Item[]::new);
					Arrays.stream(now).filter(item -> !item.isNothing()).forEach(item -> ids.put(item.name, item.id));
					inventory.put(tick, now);
				}
				continue;
			}
			Item[] next = now.clone();
			if (TimelineEvent.EQUIP.equals(event.getType()))
			{
				change(next, event);
			}
			else if (TimelineEvent.CONSUME.equals(event.getType()))
			{
				use(next, event, ids);
			}
			else
			{
				continue;
			}
			now = next;
			inventory.put(tick, now);
		}
	}

	/** What you put on leaves the inventory, and what you had there takes its place. */
	private static void change(Item[] inventory, TimelineEvent event)
	{
		int tick = event.getTick();
		int at = find(inventory, item -> event.getTo() != null && event.getTo().equals(item.name));
		Item old = event.getFrom() == null ? Item.nothing(tick)
			: new Item(event.getFromId() == null ? -1 : event.getFromId(), 1, event.getFrom(), tick);
		if (at < 0)
		{
			at = old.isNothing() ? -1 : find(inventory, Item::isNothing);
		}
		if (at >= 0)
		{
			inventory[at] = old;
		}
	}

	private static void use(Item[] inventory, TimelineEvent event, Map<String, Integer> ids)
	{
		int tick = event.getTick();
		if (!"potion".equals(event.getKind()))
		{
			int at = find(inventory, item -> Objects.equals(event.getItem(), item.name));
			if (at >= 0)
			{
				inventory[at] = Item.nothing(tick);
			}
			return;
		}
		int fewest = Integer.MAX_VALUE;
		int at = -1;
		for (int i = 0; i < inventory.length; i++)
		{
			int doses = dosesOf(inventory[i], event.getItem());
			if (doses > 0 && doses < fewest)
			{
				fewest = doses;
				at = i;
			}
		}
		if (at >= 0)
		{
			String name = event.getItem() + "(" + (fewest - 1) + ")";
			// Without the right picture, the one with a dose more is close enough
			inventory[at] = fewest == 1 ? Item.nothing(tick) : new Item(ids.getOrDefault(name, inventory[at].id), 1, name, tick);
		}
	}

	private static int dosesOf(Item item, String potion)
	{
		Matcher matcher = item.isNothing() ? null : DOSES.matcher(item.name);
		return matcher != null && matcher.matches() && matcher.group(1).equals(potion) ? Integer.parseInt(matcher.group(2)) : 0;
	}

	private static int find(Item[] items, Predicate<Item> wanted)
	{
		for (int i = 0; i < items.length; i++)
		{
			if (wanted.test(items[i]))
			{
				return i;
			}
		}
		return -1;
	}

	/** Whether nothing is known yet of your prayers and levels, as the fight hasn't started. */
	boolean isBefore(double tick)
	{
		return tick < (prayers.isEmpty() ? 0 : prayers.firstKey());
	}

	Set<String> prayersAt(double tick)
	{
		Map.Entry<Integer, Set<String>> on = prayers.floorEntry(floor(tick));
		return on == null ? Collections.emptySet() : on.getValue();
	}

	/** The overhead prayer that was on, or null. */
	String protectionAt(double tick)
	{
		return prayersAt(tick).stream().filter(PROTECTION::contains).findFirst().orElse(null);
	}

	/** @return null when the skill wasn't recorded */
	Level levelAt(String skill, double tick)
	{
		TreeMap<Integer, Level> all = levels.get(skill);
		return all == null ? null : valueAt(all, tick);
	}

	/** The combat levels that aren't what they normally are. */
	Map<String, Level> boostsAt(double tick)
	{
		Map<String, Level> boosts = new LinkedHashMap<>();
		for (String skill : levels.keySet())
		{
			Level level = levelAt(skill, tick);
			if (!HITPOINTS.equals(skill) && !PRAYER.equals(skill) && level.level != level.base)
			{
				boosts.put(skill, level);
			}
		}
		return boosts;
	}

	/** Every change of a level, by tick. */
	TreeMap<Integer, Level> levelsOf(String skill)
	{
		return levels.getOrDefault(skill, new TreeMap<>());
	}

	/** Special attack energy; null for kills from before that was recorded. */
	Integer energyAt(double tick)
	{
		return energy.isEmpty() ? null : valueAt(energy, tick);
	}

	boolean hasThrall(double tick)
	{
		Map.Entry<Integer, Boolean> up = thrall.floorEntry(floor(tick));
		return up != null && up.getValue();
	}

	/** Every time a thrall came or went. */
	TreeMap<Integer, Boolean> thralls()
	{
		return thrall;
	}

	/** What you wore, by slot; null when that wasn't recorded. */
	Map<String, Item> wornAt(double tick)
	{
		return worn.isEmpty() ? null : valueAt(worn, tick);
	}

	/** The item id of the weapon you held; null with bare hands or when it isn't known. */
	Integer weaponAt(double tick)
	{
		Map<String, Item> all = wornAt(tick);
		Item weapon = all == null ? null : all.get(WEAPON);
		return weapon == null || weapon.id < 0 ? null : weapon.id;
	}

	/** The inventory, slot by slot; null when that wasn't recorded. */
	Item[] inventoryAt(double tick)
	{
		return inventory.isEmpty() ? null : valueAt(inventory, tick);
	}

	boolean isInventoryExact()
	{
		return exact;
	}

	/** The last value at a moment, or the first one before there was any. */
	private static <T> T valueAt(TreeMap<Integer, T> values, double tick)
	{
		Map.Entry<Integer, T> entry = values.floorEntry(floor(tick));
		return entry == null ? values.firstEntry().getValue() : entry.getValue();
	}

	private static int floor(double tick)
	{
		return (int) Math.floor(tick);
	}
}
