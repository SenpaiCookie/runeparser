package com.runeparser.replay;

import java.awt.image.BufferedImage;

/** The game's own pictures. Each is null until the client has it. */
public interface Pictures
{
	/** The icon over your head of a protection prayer. */
	BufferedImage overhead(String prayer);

	/** A prayer as it looks in the prayer book when it's on. */
	BufferedImage prayer(String name);

	/** A skill's small icon. */
	BufferedImage skill(String name);

	/** What stands for having a thrall. */
	BufferedImage thrall();

	/** An item as it looks in the inventory, with how many there are when it's more than one. */
	BufferedImage item(int id, int amount);

	/** What the game shows in an equipment slot with nothing in it. */
	BufferedImage emptySlot(String slot);

	/** What an NPC looks like, from the front. */
	BufferedImage npc(Integer id, String name);
}
