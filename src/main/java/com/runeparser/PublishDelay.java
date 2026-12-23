package com.runeparser;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * How long an uploaded kill stays off the public rankings site, so nobody can use the site to see
 * what you are fighting right now. You can still open it yourself, and publish it early.
 */
@Getter
@RequiredArgsConstructor
public enum PublishDelay
{
	ONE_HOUR("1 hour", 60),
	SIX_HOURS("6 hours", 6 * 60),
	ONE_DAY("1 day", 24 * 60),
	ONE_WEEK("1 week", 7 * 24 * 60);

	/** Wilderness bosses are where players hunt each other, so their kills wait at least this long. */
	public static final int WILDERNESS_MINUTES = 6 * 60;

	private final String label;
	private final int minutes;

	/** The delay for a kill: at least {@link #WILDERNESS_MINUTES} in the Wilderness. */
	public int minutesFor(boolean wilderness)
	{
		return wilderness ? Math.max(minutes, WILDERNESS_MINUTES) : minutes;
	}

	/** Whether something with this public time (Unix seconds, null for already public) is still hidden. */
	public static boolean isHidden(Long publicAt)
	{
		return publicAt != null && publicAt * 1000 > System.currentTimeMillis();
	}

	@Override
	public String toString()
	{
		return label;
	}
}
