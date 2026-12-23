package com.runeparser.track;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the game's own boss timer from messages like "Fight duration: 1:35.40. Personal best: 1:10". Not
 * "Challenge duration": that's the whole Gauntlet, not the fight with the Hunllef.
 */
public final class DurationParser
{
	private static final Pattern DURATION = Pattern.compile("Fight duration: ?((?:\\d+:)?\\d+:\\d+(?:\\.\\d+)?)");

	private DurationParser()
	{
	}

	/**
	 * @param message chat message with tags already removed
	 * @return the duration in seconds, or null if the message has none
	 */
	public static Double fromMessage(String message)
	{
		Matcher matcher = DURATION.matcher(message);
		return matcher.find() ? parseSeconds(matcher.group(1)) : null;
	}

	/** "1:35.40" -> 95.4, "1:02:03" -> 3723; null for anything that isn't a time above zero. */
	static Double parseSeconds(String text)
	{
		String[] parts = text.split(":");
		try
		{
			double seconds = Double.parseDouble(parts[parts.length - 1]);
			int multiplier = 60;
			for (int i = parts.length - 2; i >= 0; i--)
			{
				seconds += Integer.parseInt(parts[i]) * multiplier;
				multiplier *= 60;
			}
			return seconds > 0 ? seconds : null;
		}
		catch (NumberFormatException e)
		{
			return null;
		}
	}

	/** 95.4 -> "1:35.4", 95 -> "1:35". */
	public static String format(double seconds)
	{
		int whole = (int) Math.floor(seconds);
		int tenths = (int) Math.round((seconds - whole) * 10);
		if (tenths == 10)
		{
			whole++;
			tenths = 0;
		}
		String text = (whole / 60) + ":" + String.format(Locale.ROOT, "%02d", whole % 60);
		return tenths > 0 ? text + "." + tenths : text;
	}
}
