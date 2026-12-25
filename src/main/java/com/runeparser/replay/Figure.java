package com.runeparser.replay;

import com.runeparser.track.LookEvent;
import lombok.Value;

/** What decides a model: which NPC it is, for you what you wear, or which graphic. */
@Value
class Figure
{
	/** The NPC id; null when it's something else. */
	Integer npc;
	/** The id of a graphic; null when it's something else. */
	Integer graphic;
	int[] equipment;
	int[] colors;
	boolean female;

	static Figure npc(int id)
	{
		return new Figure(id, null, null, null, false);
	}

	static Figure graphic(int id)
	{
		return new Figure(null, id, null, null, false);
	}

	/** @return null when the look doesn't say */
	static Figure of(LookEvent look)
	{
		if (look.getNpc() != null && look.getNpc() >= 0)
		{
			return npc(look.getNpc());
		}
		return look.getEquipment() == null ? null
			: new Figure(null, null, look.getEquipment(), look.getColors(), Boolean.TRUE.equals(look.getFemale()));
	}
}
