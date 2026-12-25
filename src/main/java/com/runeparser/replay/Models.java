package com.runeparser.replay;

/** Where the 3D view gets the game's models from. */
interface Models
{
	/** Another moment is going to be drawn, so what was asked for before and isn't there yet no longer matters. */
	void next();

	/** The same, but to have ready for a moment that is still to come. What it returns means nothing. */
	Models ahead();

	/**
	 * A figure in a pose. Swing thread only.
	 *
	 * @param action the animation it plays, or -1
	 * @param actionTicks how long that has been going on, in ticks
	 * @param ending whether the figure goes away with this animation, so it stays as it ends
	 * @param pose the animation for standing or walking, or -1
	 * @param poseTicks how long that has been going on
	 * @return null when it isn't there yet; it's being fetched then
	 */
	Mesh mesh(Figure figure, int action, double actionTicks, boolean ending, int pose, double poseTicks);

	/**
	 * Something in the air, on the floor or on somebody. Swing thread only.
	 *
	 * @param ticks how long it has been there
	 * @param repeat whether it goes on for as long as it's asked for, or ends by itself
	 * @return {@link Mesh#NOTHING} when it has ended, {@link Mesh#MISSING} when it can't be shown, and null when it isn't there yet
	 */
	Mesh graphic(int id, double ticks, boolean repeat);
}
