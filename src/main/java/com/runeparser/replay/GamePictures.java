package com.runeparser.replay;

import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;
import javax.swing.SwingUtilities;
import net.runelite.api.Skill;
import net.runelite.api.gameval.SpriteID;
import net.runelite.client.game.ItemManager;
import net.runelite.client.game.SkillIconManager;
import net.runelite.client.game.SpriteManager;
import net.runelite.client.util.AsyncBufferedImage;

/** {@link Pictures} from the client. Swing thread only; what it doesn't have yet is asked for, and drawn when it's there. */
public final class GamePictures implements Pictures
{
	private static final int NPC_SIZE = 128;

	private final ItemManager items;
	private final SpriteManager sprites;
	private final SkillIconManager skills;
	private final Function<String, Integer> npcIds;
	private final Runnable onArrival;
	private Models models;
	/** By sprite and file in it. */
	private final Map<Long, BufferedImage> spriteImages = new HashMap<>();
	/** By item and amount. */
	private final Map<Long, AsyncBufferedImage> itemImages = new HashMap<>();
	private final Map<Integer, BufferedImage> npcs = new HashMap<>();

	/** @param npcIds an NPC id for a boss's name, for kills that don't have the id themselves */
	public GamePictures(ItemManager items, SpriteManager sprites, SkillIconManager skills, Function<String, Integer> npcIds, Runnable onArrival)
	{
		this.items = items;
		this.sprites = sprites;
		this.skills = skills;
		this.npcIds = npcIds;
		this.onArrival = onArrival;
	}

	public void setModels(GameModels models)
	{
		this.models = models;
	}

	private BufferedImage sprite(int id, int file)
	{
		long key = (long) id << 32 | file;
		if (!spriteImages.containsKey(key))
		{
			spriteImages.put(key, null);
			sprites.getSpriteAsync(id, file, image -> SwingUtilities.invokeLater(() ->
			{
				spriteImages.put(key, image);
				onArrival.run();
			}));
		}
		return spriteImages.get(key);
	}

	@Override
	public BufferedImage overhead(String prayer)
	{
		// The order they have in the game's picture
		int file = "Protect From Melee".equals(prayer) ? 0 : "Protect From Missiles".equals(prayer) ? 1 : 2;
		return sprite(SpriteID.HEADICONS_PRAYER, file);
	}

	@Override
	public BufferedImage prayer(String name)
	{
		int id = prayerSprite(name);
		return id < 0 ? null : sprite(id, 0);
	}

	private static int prayerSprite(String name)
	{
		switch (name)
		{
			case "Thick Skin":
				return SpriteID.Prayeron.THICK_SKIN;
			case "Burst Of Strength":
				return SpriteID.Prayeron.BURST_OF_STRENGTH;
			case "Clarity Of Thought":
				return SpriteID.Prayeron.CLARITY_OF_THOUGHT;
			case "Sharp Eye":
				return SpriteID.Prayeron.SHARP_EYE;
			case "Mystic Will":
				return SpriteID.Prayeron.MYSTIC_WILL;
			case "Rock Skin":
				return SpriteID.Prayeron.ROCK_SKIN;
			case "Superhuman Strength":
				return SpriteID.Prayeron.SUPERHUMAN_STRENGTH;
			case "Improved Reflexes":
				return SpriteID.Prayeron.IMPROVED_REFLEXES;
			case "Rapid Restore":
				return SpriteID.Prayeron.RAPID_RESTORE;
			case "Rapid Heal":
				return SpriteID.Prayeron.RAPID_HEAL;
			case "Protect Item":
				return SpriteID.Prayeron.PROTECT_ITEM;
			case "Hawk Eye":
				return SpriteID.Prayeron.HAWK_EYE;
			case "Mystic Lore":
				return SpriteID.Prayeron.MYSTIC_LORE;
			case "Steel Skin":
				return SpriteID.Prayeron.STEEL_SKIN;
			case "Ultimate Strength":
				return SpriteID.Prayeron.ULTIMATE_STRENGTH;
			case "Incredible Reflexes":
				return SpriteID.Prayeron.INCREDIBLE_REFLEXES;
			case "Protect From Magic":
				return SpriteID.Prayeron.PROTECT_FROM_MAGIC;
			case "Protect From Missiles":
				return SpriteID.Prayeron.PROTECT_FROM_MISSILES;
			case "Protect From Melee":
				return SpriteID.Prayeron.PROTECT_FROM_MELEE;
			case "Eagle Eye":
				return SpriteID.Prayeron.EAGLE_EYE;
			case "Mystic Might":
				return SpriteID.Prayeron.MYSTIC_MIGHT;
			case "Retribution":
				return SpriteID.Prayeron.RETRIBUTION;
			case "Redemption":
				return SpriteID.Prayeron.REDEMPTION;
			case "Smite":
				return SpriteID.Prayeron.SMITE;
			case "Chivalry":
				return SpriteID.Prayeron.CHIVALRY;
			case "Deadeye":
				return SpriteID.Prayeron.DEADEYE;
			case "Mystic Vigour":
				return SpriteID.Prayeron.MYSTIC_VIGOUR;
			case "Piety":
				return SpriteID.Prayeron.PIETY;
			case "Preserve":
				return SpriteID.Prayeron.PRESERVE;
			case "Rigour":
				return SpriteID.Prayeron.RIGOUR;
			case "Augury":
				return SpriteID.Prayeron.AUGURY;
			case "Zeal":
				return SpriteID.Prayeron.ZEAL;
			default:
				return -1;
		}
	}

	@Override
	public BufferedImage skill(String name)
	{
		return Arrays.stream(Skill.values()).filter(skill -> skill.getName().equals(name)).findFirst()
			.map(skill -> skills.getSkillImage(skill, true)).orElse(null);
	}

	@Override
	public BufferedImage thrall()
	{
		return sprite(SpriteID.MagicNecroOn.RESURRECT_GREATER_ZOMBIE, 0);
	}

	@Override
	public BufferedImage item(int id, int amount)
	{
		return itemImages.computeIfAbsent((long) id << 32 | amount, key ->
		{
			AsyncBufferedImage image = items.getImage(id, amount, amount > 1);
			image.onLoaded(() -> SwingUtilities.invokeLater(onArrival));
			return image;
		});
	}

	@Override
	public BufferedImage emptySlot(String slot)
	{
		int id = slotSprite(slot);
		return id < 0 ? null : sprite(id, 0);
	}

	private static int slotSprite(String slot)
	{
		switch (slot)
		{
			case "Head":
				return SpriteID.Wornicons.HEAD;
			case "Cape":
				return SpriteID.Wornicons.CAPE;
			case "Amulet":
				return SpriteID.Wornicons.NECK;
			case "Ammo":
				return SpriteID.Wornicons.AMMUNITION;
			case "Weapon":
				return SpriteID.Wornicons.WEAPON;
			case "Body":
				return SpriteID.Wornicons.TORSO;
			case "Shield":
				return SpriteID.Wornicons.SHIELD;
			case "Legs":
				return SpriteID.Wornicons.LEGS;
			case "Gloves":
				return SpriteID.Wornicons.HANDS;
			case "Boots":
				return SpriteID.Wornicons.FEET;
			case "Ring":
				return SpriteID.Wornicons.RING;
			default:
				return -1;
		}
	}

	@Override
	public BufferedImage npc(Integer id, String name)
	{
		Integer known = id != null ? id : name == null ? null : npcIds.apply(name);
		if (known == null || models == null)
		{
			return null;
		}
		BufferedImage picture = npcs.get(known);
		if (picture == null)
		{
			Mesh mesh = models.mesh(Figure.npc(known), -1, 0, false, -1, 0);
			if (mesh != null)
			{
				picture = Portrait.of(mesh, NPC_SIZE);
				npcs.put(known, picture);
			}
		}
		return picture;
	}
}
