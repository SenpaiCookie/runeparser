package com.runeparser.track;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.runeparser.calc.Loadout;
import com.runeparser.calc.WeaponCategory;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.IntStream;
import net.runelite.api.Client;
import net.runelite.api.EquipmentInventorySlot;
import net.runelite.api.Item;
import net.runelite.api.ItemContainer;
import net.runelite.api.gameval.InventoryID;
import net.runelite.api.gameval.ItemID;
import net.runelite.api.gameval.VarPlayerID;
import net.runelite.api.gameval.VarbitID;
import net.runelite.client.game.ItemEquipmentStats;
import net.runelite.client.game.ItemStats;
import org.junit.Test;

/** The ammo that's fired, with a quiver that has an ammo slot of its own. */
public class LoadoutCaptureTest
{
	private static final int BLESSING = 1, UNCHARGED = ItemID.DIZANAS_QUIVER_UNCHARGED, BLESSED = ItemID.DIZANAS_QUIVER_INFINITE;
	private static final int BOW_TYPE = 3, CROSSBOW_TYPE = 5, SCYTHE_TYPE = 14;

	private final Map<Integer, String> names = new HashMap<>();
	private final Map<Integer, ItemStats> stats = new HashMap<>();
	private final Map<Integer, Integer> varps = new HashMap<>();
	private final Map<Integer, Integer> varbits = new HashMap<>();
	private final Map<Integer, Item> worn = new HashMap<>();
	private final Item[] inventory = new Item[28];
	private final ItemNames items = new ItemNames(null)
	{
		@Override
		public String name(int itemId)
		{
			return names.get(itemId);
		}

		@Override
		public boolean isQuiver(int itemId)
		{
			return itemId == UNCHARGED || itemId == BLESSED;
		}
	};
	private final Client client = fakeClient();

	public LoadoutCaptureTest()
	{
		item(ItemID.TWISTED_BOW, "Twisted bow", 70, 20);
		item(ItemID.ZARYTE_XBOW, "Zaryte crossbow", 110, 0);
		item(ItemID.BOW_OF_FAERDHINEN_INFINITE, "Bow of faerdhinen (c)", 128, 106);
		item(ItemID.SCYTHE_OF_VITUR, "Scythe of Vitur", 0, 0);
		item(ItemID.DRAGON_ARROW, "Dragon arrow", 0, 60);
		item(ItemID.DRAGON_BOLTS_ENCHANTED_RUBY, "Ruby dragon bolts (e)", 0, 122);
		item(UNCHARGED, "Dizana's quiver (uncharged)", 18, 3);
		item(BLESSED, "Blessed dizana's quiver", 18, 3);
		names.put(BLESSING, "Rada's blessing 4");
		Arrays.fill(inventory, new Item(-1, 0));
	}

	@Test
	public void theWeaponPicksTheSlot()
	{
		wear(BLESSED, ItemID.DRAGON_BOLTS_ENCHANTED_RUBY, ItemID.DRAGON_ARROW);
		// Arrows out of the quiver, not the strength of the bolts next to them; a charged quiver adds 10 and 1
		assertAmmo(10, 61, "dragonarrow", ItemID.TWISTED_BOW, BOW_TYPE);
		assertAmmo(10, 123, "rubydragonbolts(e)", ItemID.ZARYTE_XBOW, CROSSBOW_TYPE);
		assertAmmo(0, 0, null, ItemID.BOW_OF_FAERDHINEN_INFINITE, BOW_TYPE);
		assertAmmo(0, 0, null, ItemID.SCYTHE_OF_VITUR, SCYTHE_TYPE);
	}

	@Test
	public void aBlessingLeavesItToTheQuiver()
	{
		wear(UNCHARGED, BLESSING, ItemID.DRAGON_ARROW);
		Loadout loadout = assertAmmo(0, 60, "dragonarrow", ItemID.TWISTED_BOW, BOW_TYPE);
		assertEquals(88, loadout.getRangedBonus());
		assertEquals(23, loadout.getRangedStrengthBonus());
		assertTrue(loadout.getGearNames().contains("Rada's blessing 4"));
		assertTrue(loadout.getGearNames().contains("Dragon arrow"));
	}

	@Test
	public void theAmmoSlotGoesFirst()
	{
		item(2, "Amethyst arrow", 0, 55);
		wear(BLESSED, 2, ItemID.DRAGON_ARROW);
		assertAmmo(10, 56, "amethystarrow", ItemID.TWISTED_BOW, BOW_TYPE);
	}

	@Test
	public void aQuiverThatIsNotWornOrIsEmptyDoesNothing()
	{
		wear(BLESSED, BLESSING, ItemID.DRAGON_ARROW);
		varps.put(VarPlayerID.DIZANAS_QUIVER_TEMP_AMMO_AMOUNT, 0);
		assertAmmo(0, 0, null, ItemID.TWISTED_BOW, BOW_TYPE);
		assertNull(Ammo.inQuiver(client));
		// The game still knows what's in it while it's in the inventory
		item(3, "Infernal cape", 1, 0);
		wear(3, BLESSING, ItemID.DRAGON_ARROW);
		assertAmmo(0, 0, null, ItemID.TWISTED_BOW, BOW_TYPE);
	}

	@Test
	public void theTimelineHasTheQuiverWhileItIsWornOrCarried()
	{
		TimelineRecorder recorder = new TimelineRecorder(client, items);
		wear(BLESSED, BLESSING, ItemID.DRAGON_ARROW);
		TimelineEvent.InventorySlot arrows = new TimelineEvent.InventorySlot(ItemID.DRAGON_ARROW, 4000, "Dragon arrow");
		assertEquals(Collections.singletonList(arrows), recorder.gearSnapshot(0).getQuiver());

		item(3, "Infernal cape", 1, 0);
		put(EquipmentInventorySlot.CAPE, 3);
		assertNull(recorder.gearSnapshot(0).getQuiver());
		inventory[5] = new Item(BLESSED, 1);
		assertEquals(Collections.singletonList(arrows), recorder.gearSnapshot(0).getQuiver());

		varps.put(VarPlayerID.DIZANAS_QUIVER_TEMP_AMMO, -1);
		assertNull(recorder.gearSnapshot(0).getQuiver());
	}

	@Test
	public void someWeaponsOnlyTakeTheirOwn()
	{
		assertTrue(Ammo.fires(WeaponCategory.CROSSBOW, "Ascension crossbows", "Diamond ascension bolts (e)"));
		assertFalse(Ammo.fires(WeaponCategory.CROSSBOW, "Ascension crossbows", "Ruby dragon bolts (e)"));
		assertFalse(Ammo.fires(WeaponCategory.CROSSBOW, "Zaryte crossbow", "Diamond ascension bolts (e)"));
		assertTrue(Ammo.fires(WeaponCategory.CROSSBOW, "Heavy ballista", "Dragon javelin"));
		assertFalse(Ammo.fires(WeaponCategory.CROSSBOW, "Heavy ballista", "Ruby dragon bolts (e)"));
		assertFalse(Ammo.isImproved(BLESSED, "Dragon javelin"));
		assertFalse(Ammo.fires(WeaponCategory.BOW, "Craw's bow", "Dragon arrow"));
		assertFalse(Ammo.fires(WeaponCategory.THROWN, "Toxic blowpipe", "Dragon arrow"));
		assertFalse(Ammo.fires(null, "Twisted bow", "Dragon arrow"));
	}

	private Loadout assertAmmo(int ranged, int strength, String fired, int weapon, int type)
	{
		put(EquipmentInventorySlot.WEAPON, weapon);
		varbits.put(VarbitID.COMBAT_WEAPON_CATEGORY, type);
		Loadout loadout = new LoadoutCapture(client, stats::get, items).capture();
		assertEquals(ranged, loadout.getAmmoRangedBonus());
		assertEquals(strength, loadout.getAmmoRangedStrengthBonus());
		for (String ammo : new String[]{"dragonarrow", "amethystarrow", "rubydragonbolts(e)"})
		{
			assertEquals(ammo, ammo.equals(fired), loadout.wearsExactly(ammo));
		}
		return loadout;
	}

	private void wear(int cape, int ammo, int inQuiver)
	{
		put(EquipmentInventorySlot.CAPE, cape);
		put(EquipmentInventorySlot.AMMO, ammo);
		varps.put(VarPlayerID.DIZANAS_QUIVER_TEMP_AMMO, inQuiver);
		varps.put(VarPlayerID.DIZANAS_QUIVER_TEMP_AMMO_AMOUNT, 4000);
	}

	private void put(EquipmentInventorySlot slot, int id)
	{
		worn.put(slot.getSlotIdx(), new Item(id, 1));
	}

	private void item(int id, String name, int ranged, int strength)
	{
		names.put(id, name);
		stats.put(id, new ItemStats(true, 0, 0, ItemEquipmentStats.builder().arange(ranged).rstr(strength).aspeed(5).build()));
	}

	private ItemContainer container(int id)
	{
		Item[] contents = id == InventoryID.INV ? inventory
			: IntStream.range(0, 14).mapToObj(slot -> worn.getOrDefault(slot, new Item(-1, 0))).toArray(Item[]::new);
		return (ItemContainer) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{ItemContainer.class},
			(proxy, method, args) -> "getItems".equals(method.getName()) ? contents : contents[(Integer) args[0]]);
	}

	private Client fakeClient()
	{
		return (Client) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{Client.class}, (proxy, method, args) ->
		{
			switch (method.getName())
			{
				case "getItemContainer":
					return container((Integer) args[0]);
				case "getVarpValue":
					return varps.getOrDefault((Integer) args[0], 0);
				case "getVarbitValue":
					return varbits.getOrDefault((Integer) args[0], 0);
				case "getBoostedSkillLevel":
				case "getRealSkillLevel":
					return 99;
				default:
					return null;
			}
		});
	}
}
