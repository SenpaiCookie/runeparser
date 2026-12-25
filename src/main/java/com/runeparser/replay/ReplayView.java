package com.runeparser.replay;

import java.awt.Graphics2D;
import java.util.Set;

/** A way to look at a replay. Swing thread only. */
interface ReplayView
{
	/**
	 * Draws a moment of the replay.
	 *
	 * @param tick in between two ticks while it's playing
	 * @param marks the tiles to mark on the floor
	 */
	void paint(Graphics2D g, int width, int height, Replay replay, double tick, Set<TileMark> marks);

	/** The mouse was dragged this far over the view. */
	void drag(int dx, int dy);

	/** The mouse wheel turned, up when it's negative. */
	void zoom(double notches);
}
