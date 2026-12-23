package com.runeparser.track;

import java.util.HashMap;
import java.util.Map;
import net.runelite.api.ParamID;
import net.runelite.client.game.ItemManager;

/**
 * Cached item names, and what else the game knows about items. Client thread only.
 */
public class ItemNames
{
	private final ItemManager itemManager;
	private final Map<Integer, String> names = new HashMap<>();
	private final Map<Integer, Boolean> stackable = new HashMap<>();
	private final Map<Integer, Boolean> quivers = new HashMap<>();

	public ItemNames(ItemManager itemManager)
	{
		this.itemManager = itemManager;
	}

	public String name(int itemId)
	{
		return names.computeIfAbsent(itemId, id -> itemManager.getItemComposition(id).getName());
	}

	public boolean isStackable(int itemId)
	{
		return stackable.computeIfAbsent(itemId, id -> itemManager.getItemComposition(id).isStackable());
	}

	/** Whether it's a cape with an ammo slot of its own: Dizana's quiver in all its forms. */
	public boolean isQuiver(int itemId)
	{
		return quivers.computeIfAbsent(itemId, id -> itemManager.getItemComposition(id).getIntValue(ParamID.QUIVER_AMMO_AVAILABLE) == 1);
	}
}
