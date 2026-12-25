package com.runeparser.track;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** What a fight cost you, counted from its timeline. */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class Tally
{
	/** Goes up when something is counted in another way, so that kills from before are counted again. */
	private static final int VERSION = 1;

	private int ticksLost;
	private int damageTaken;
	private int version;

	public Tally(int ticksLost, int damageTaken)
	{
		this(ticksLost, damageTaken, VERSION);
	}

	/** Whether a kill has one, counted the way it is now. */
	static boolean isIn(KillRecord kill)
	{
		return kill.getTally() != null && kill.getTally().version == VERSION;
	}
}
