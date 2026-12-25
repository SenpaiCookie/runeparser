package com.runeparser.replay;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** The tiles the replay can mark on the floor. Each can be turned off. */
enum TileMark
{
	YOU("You", "Your true tile: where the game has you, while you still walk there", Marks.YOU),
	CLICK("Click", "The tile you clicked to go to", new Color(0xFF, 0xE6, 0x5C)),
	BOSS("Boss", "The boss's true tiles", Marks.BOSS),
	OTHERS("Others", "The true tiles of the other monsters", Marks.ADD),
	HAZARDS("Hazards", "The true tiles of what the boss sends at you, such as Vardorvis' axes", new Color(0xD8, 0x7C, 0xFF));

	private static final String BETWEEN = ",";

	final String label;
	final String description;
	final Color color;

	TileMark(String label, String description, Color color)
	{
		this.label = label;
		this.description = description;
		this.color = color;
	}

	/** Tiles to mark, from the south-west one. */
	static final class Square
	{
		final TileMark mark;
		final int x;
		final int y;
		final int size;

		private Square(TileMark mark, int x, int y, int size)
		{
			this.mark = mark;
			this.x = x;
			this.y = y;
			this.size = size;
		}
	}

	/** @param saved what {@link #write} made of it, or null for all of them */
	static Set<TileMark> read(String saved)
	{
		Set<TileMark> marks = EnumSet.allOf(TileMark.class);
		if (saved != null)
		{
			List<String> names = List.of(saved.split(BETWEEN));
			marks.removeIf(mark -> !names.contains(mark.name()));
		}
		return marks;
	}

	static String write(Collection<TileMark> marks)
	{
		return marks.stream().map(TileMark::name).collect(Collectors.joining(BETWEEN));
	}

	/** What there is to mark at a moment, you last. */
	static List<Square> at(Replay replay, double tick, Set<TileMark> wanted)
	{
		List<Square> squares = new ArrayList<>();
		for (Mover npc : replay.npcs)
		{
			TileMark mark = of(replay, npc);
			Mover.Step tile = wanted.contains(mark) && npc.isHere(tick) ? npc.trueTile(tick) : null;
			if (tile != null)
			{
				squares.add(new Square(mark, tile.x, tile.y, npc.size));
			}
		}
		Replay.Tile going = wanted.contains(CLICK) ? replay.goingAt(tick) : null;
		if (going != null)
		{
			squares.add(new Square(CLICK, going.x, going.y, 1));
		}
		Mover.Step mine = wanted.contains(YOU) ? replay.you.trueTile(tick) : null;
		if (mine != null)
		{
			squares.add(new Square(YOU, mine.x, mine.y, 1));
		}
		return squares;
	}

	/** Whether a replay ever has anything of this to mark. */
	boolean isIn(Replay replay)
	{
		return this == YOU ? replay.hasTiles() : this == CLICK ? replay.hasClicks()
			: replay.npcs.stream().anyMatch(npc -> of(replay, npc) == this);
	}

	private static TileMark of(Replay replay, Mover npc)
	{
		return npc.hazard ? HAZARDS : replay.isBoss(npc) ? BOSS : OTHERS;
	}
}
