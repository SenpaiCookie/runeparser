package com.runeparser.track;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.runelite.api.Client;
import net.runelite.api.EnumComposition;
import net.runelite.api.EnumID;
import net.runelite.api.Item;
import net.runelite.api.ItemContainer;
import net.runelite.api.Prayer;
import net.runelite.api.Skill;
import net.runelite.api.gameval.InventoryID;
import net.runelite.api.gameval.VarPlayerID;
import net.runelite.api.gameval.VarbitID;
import net.runelite.client.util.Text;

/**
 * Watches the player's worn items, inventory and prayers and turns changes into timeline events:
 * gear switches as they happen, food and potions once the tick is over (a switch moves items out
 * of the inventory too, so we need the whole tick to tell the two apart).
 *
 * Client thread only.
 */
public class TimelineRecorder
{
	private static final int EQUIPMENT_SLOTS = 14;
	private static final int INVENTORY_SLOTS = 28;
	private static final String[] SPELLBOOKS = {"Standard", "Ancient", "Lunar", "Arceuus"};
	/** Rune type and amount of each rune pouch slot (the divine pouch has four, the others three). */
	private static final int[][] RUNE_POUCH_SLOTS = {
		{VarbitID.RUNE_POUCH_TYPE_1, VarbitID.RUNE_POUCH_QUANTITY_1},
		{VarbitID.RUNE_POUCH_TYPE_2, VarbitID.RUNE_POUCH_QUANTITY_2},
		{VarbitID.RUNE_POUCH_TYPE_3, VarbitID.RUNE_POUCH_QUANTITY_3},
		{VarbitID.RUNE_POUCH_TYPE_4, VarbitID.RUNE_POUCH_QUANTITY_4},
		{VarbitID.RUNE_POUCH_TYPE_5, VarbitID.RUNE_POUCH_QUANTITY_5},
		{VarbitID.RUNE_POUCH_TYPE_6, VarbitID.RUNE_POUCH_QUANTITY_6},
	};
	/** Levels followed over the fight: hitpoints and prayer points, and boosts on the combat skills. */
	private static final Skill[] TRACKED_SKILLS = {
		Skill.HITPOINTS, Skill.PRAYER, Skill.ATTACK, Skill.STRENGTH, Skill.DEFENCE, Skill.RANGED, Skill.MAGIC,
	};

	private final Client client;
	private final ItemNames items;
	private final Map<Integer, Prayer> prayerByVarbit = new HashMap<>();

	private int[] lastEquipment;
	private Map<Integer, Integer> lastInventory;
	private final Map<Skill, Integer> lastLevels = new EnumMap<>(Skill.class);

	private int pendingTick = Integer.MIN_VALUE;
	private final Map<Integer, Integer> pendingRemoved = new HashMap<>();
	private final Set<Integer> pendingEquipped = new HashSet<>();

	public TimelineRecorder(Client client, ItemNames items)
	{
		this.client = client;
		this.items = items;
		for (Prayer prayer : Prayer.values())
		{
			if (prayer.getVarbit() > 0)
			{
				prayerByVarbit.put(prayer.getVarbit(), prayer);
			}
		}
	}

	public void reset()
	{
		lastEquipment = null;
		lastInventory = null;
		lastLevels.clear();
		pendingRemoved.clear();
		pendingEquipped.clear();
		pendingTick = Integer.MIN_VALUE;
	}

	/** Takes a baseline when there is none, and finishes the food/potion check of earlier ticks. */
	public List<TimelineEvent> onGameTick(int tick)
	{
		if (lastEquipment == null)
		{
			lastEquipment = ids(client.getItemContainer(InventoryID.WORN));
		}
		if (lastInventory == null)
		{
			lastInventory = counts(client.getItemContainer(InventoryID.INV));
		}
		return flushBefore(tick);
	}

	public List<TimelineEvent> onEquipmentChanged(int tick, ItemContainer container)
	{
		List<TimelineEvent> events = new ArrayList<>(flushBefore(tick));
		int[] now = ids(container);
		if (lastEquipment != null)
		{
			events.addAll(TimelineDiffs.equipmentChanges(tick, lastEquipment, now, items::name));
			for (int i = 0; i < now.length; i++)
			{
				if (now[i] >= 0 && now[i] != lastEquipment[i])
				{
					pendingEquipped.add(now[i]);
				}
			}
		}
		lastEquipment = now;
		pendingTick = tick;
		return events;
	}

	public List<TimelineEvent> onInventoryChanged(int tick, ItemContainer container)
	{
		List<TimelineEvent> events = new ArrayList<>(flushBefore(tick));
		Map<Integer, Integer> now = counts(container);
		if (lastInventory != null)
		{
			TimelineDiffs.addDecreases(lastInventory, now, pendingRemoved);
		}
		lastInventory = now;
		pendingTick = tick;
		return events;
	}

	/** @return a prayer or thrall on/off event, or null if the varbit is neither */
	public TimelineEvent onVarbitChanged(int tick, int varbitId, int value)
	{
		if (varbitId == VarbitID.ARCEUUS_RESURRECTION_ACTIVE)
		{
			return TimelineEvent.thrall(tick, value == 1);
		}
		Prayer prayer = prayerByVarbit.get(varbitId);
		return prayer == null ? null : TimelineEvent.prayer(tick, Text.titleCase(prayer), value == 1);
	}

	/** @return a level event when a followed skill's current level changed, else null */
	public TimelineEvent onStatChanged(int tick, Skill skill, int boosted, int real)
	{
		if (!isTracked(skill))
		{
			return null;
		}
		Integer last = lastLevels.put(skill, boosted);
		if (last != null && last == boosted)
		{
			// Experience gained, level the same
			return null;
		}
		return TimelineEvent.level(tick, skill.getName(), boosted, real);
	}

	private static boolean isTracked(Skill skill)
	{
		for (Skill tracked : TRACKED_SKILLS)
		{
			if (tracked == skill)
			{
				return true;
			}
		}
		return false;
	}

	/** Everything worn and every active prayer right now, for the start of a fight. */
	public TimelineEvent gearSnapshot(int tick)
	{
		int[] equipment = lastEquipment != null ? lastEquipment : ids(client.getItemContainer(InventoryID.WORN));
		Map<String, String> worn = new LinkedHashMap<>();
		Map<String, Integer> wornIds = new LinkedHashMap<>();
		for (int i = 0; i < equipment.length; i++)
		{
			if (equipment[i] >= 0)
			{
				worn.put(TimelineDiffs.slotName(i), items.name(equipment[i]));
				wornIds.put(TimelineDiffs.slotName(i), equipment[i]);
			}
		}
		List<String> prayers = new ArrayList<>();
		for (Prayer prayer : prayerByVarbit.values())
		{
			if (client.getVarbitValue(prayer.getVarbit()) == 1)
			{
				prayers.add(Text.titleCase(prayer));
			}
		}
		Collections.sort(prayers);
		TimelineEvent event = TimelineEvent.gear(tick, worn, prayers);
		event.setItemIds(wornIds);
		List<TimelineEvent.InventorySlot> inventory = inventorySlots();
		event.setInventory(inventory);
		int book = client.getVarbitValue(VarbitID.SPELLBOOK);
		event.setSpellbook(book >= 0 && book < SPELLBOOKS.length ? SPELLBOOKS[book] : null);
		if (hasRunePouch(inventory))
		{
			event.setRunePouch(runePouch());
		}
		Item ammo = hasQuiver(equipment, inventory) ? Ammo.inQuiver(client) : null;
		if (ammo != null)
		{
			event.setQuiver(Collections.singletonList(
				new TimelineEvent.InventorySlot(ammo.getId(), ammo.getQuantity(), items.name(ammo.getId()))));
		}

		Map<String, Integer> levels = new LinkedHashMap<>();
		Map<String, Integer> baseLevels = new LinkedHashMap<>();
		for (Skill skill : TRACKED_SKILLS)
		{
			int boosted = client.getBoostedSkillLevel(skill);
			levels.put(skill.getName(), boosted);
			baseLevels.put(skill.getName(), client.getRealSkillLevel(skill));
			lastLevels.put(skill, boosted);
		}
		event.setLevels(levels);
		event.setBaseLevels(baseLevels);
		event.setThrall(client.getVarbitValue(VarbitID.ARCEUUS_RESURRECTION_ACTIVE) == 1);
		event.setSpec(client.getVarpValue(VarPlayerID.SA_ENERGY) / 10);
		return event;
	}

	private static boolean hasRunePouch(List<TimelineEvent.InventorySlot> inventory)
	{
		for (TimelineEvent.InventorySlot slot : inventory)
		{
			if (slot != null && slot.getName() != null && slot.getName().toLowerCase(Locale.ROOT).contains("rune pouch"))
			{
				return true;
			}
		}
		return false;
	}

	private boolean hasQuiver(int[] equipment, List<TimelineEvent.InventorySlot> inventory)
	{
		return Arrays.stream(equipment).anyMatch(id -> id >= 0 && items.isQuiver(id))
			|| inventory.stream().anyMatch(slot -> slot != null && items.isQuiver(slot.getId()));
	}

	/** The runes in the rune pouch; the game keeps them in varbits, so nothing has to be opened. */
	private List<TimelineEvent.InventorySlot> runePouch()
	{
		List<TimelineEvent.InventorySlot> runes = new ArrayList<>();
		EnumComposition runeItems = client.getEnum(EnumID.RUNEPOUCH_RUNE);
		for (int[] slot : RUNE_POUCH_SLOTS)
		{
			int type = client.getVarbitValue(slot[0]);
			int amount = client.getVarbitValue(slot[1]);
			if (type <= 0 || amount <= 0 || runeItems == null)
			{
				continue;
			}
			int itemId = runeItems.getIntValue(type);
			if (itemId > 0)
			{
				runes.add(new TimelineEvent.InventorySlot(itemId, amount, items.name(itemId)));
			}
		}
		return runes;
	}

	/** The inventory slot by slot, null for empty slots. */
	private List<TimelineEvent.InventorySlot> inventorySlots()
	{
		List<TimelineEvent.InventorySlot> slots = new ArrayList<>(Collections.nCopies(INVENTORY_SLOTS, null));
		ItemContainer container = client.getItemContainer(InventoryID.INV);
		if (container != null)
		{
			Item[] contents = container.getItems();
			for (int i = 0; i < Math.min(contents.length, INVENTORY_SLOTS); i++)
			{
				Item item = contents[i];
				if (item.getId() >= 0 && item.getQuantity() > 0)
				{
					slots.set(i, new TimelineEvent.InventorySlot(item.getId(), item.getQuantity(), items.name(item.getId())));
				}
			}
		}
		return slots;
	}

	private List<TimelineEvent> flushBefore(int tick)
	{
		if (pendingTick >= tick)
		{
			return Collections.emptyList();
		}
		List<TimelineEvent> events = pendingRemoved.isEmpty()
			? Collections.emptyList()
			: TimelineDiffs.consumption(pendingTick, pendingRemoved, pendingEquipped, items::name, items::isStackable);
		pendingRemoved.clear();
		pendingEquipped.clear();
		pendingTick = tick;
		return events;
	}

	private static int[] ids(ItemContainer container)
	{
		int[] ids = new int[EQUIPMENT_SLOTS];
		Arrays.fill(ids, -1);
		if (container != null)
		{
			Item[] contents = container.getItems();
			for (int i = 0; i < Math.min(contents.length, ids.length); i++)
			{
				ids[i] = contents[i].getId();
			}
		}
		return ids;
	}

	private static Map<Integer, Integer> counts(ItemContainer container)
	{
		if (container == null)
		{
			return new HashMap<>();
		}
		Item[] contents = container.getItems();
		int[] ids = new int[contents.length];
		int[] quantities = new int[contents.length];
		for (int i = 0; i < contents.length; i++)
		{
			ids[i] = contents[i].getId();
			quantities[i] = contents[i].getQuantity();
		}
		return TimelineDiffs.counts(ids, quantities);
	}
}
