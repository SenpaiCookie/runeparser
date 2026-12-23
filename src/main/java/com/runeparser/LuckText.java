package com.runeparser;

import com.runeparser.track.KillRecord;
import java.awt.Color;
import java.util.Locale;
import net.runelite.client.util.QuantityFormatter;

/**
 * Words and colours for luck percentiles and parses, shared by the chat message and the panel.
 */
public final class LuckText
{
	private LuckText()
	{
	}

	public static String label(double percentile)
	{
		if (percentile < 5)
		{
			return "very unlucky";
		}
		if (percentile < 25)
		{
			return "unlucky";
		}
		if (percentile <= 75)
		{
			return "about average";
		}
		if (percentile <= 95)
		{
			return "lucky";
		}
		return "very lucky";
	}

	/** "21st", "52nd", "99th"... clamped to 1-99 so we never claim certainty. */
	public static String ordinal(double percentile)
	{
		int n = (int) Math.round(Math.max(1, Math.min(99, percentile)));
		String suffix;
		if (n % 100 >= 11 && n % 100 <= 13)
		{
			suffix = "th";
		}
		else
		{
			switch (n % 10)
			{
				case 1:
					suffix = "st";
					break;
				case 2:
					suffix = "nd";
					break;
				case 3:
					suffix = "rd";
					break;
				default:
					suffix = "th";
			}
		}
		return n + suffix;
	}

	/** "62 against 120 players": the share of the other players' bests this one beats, called a parse on the site too. */
	public static String parse(double percentile, int players)
	{
		return Math.round(percentile) + " against " + QuantityFormatter.formatNumber(players) + (players == 1 ? " player" : " players");
	}

	/**
	 * Ranking colours by percentile, in the style of raid log sites: grey, green, blue, purple,
	 * orange, pink for the very best.
	 */
	public static Color rankColor(Double percentile)
	{
		if (percentile == null)
		{
			return new Color(0x80, 0x80, 0x80);
		}
		if (percentile < 25)
		{
			return new Color(0x9D, 0x9D, 0x9D);
		}
		if (percentile < 50)
		{
			return new Color(0x1E, 0xFF, 0x00);
		}
		if (percentile < 75)
		{
			return new Color(0x00, 0x70, 0xFF);
		}
		if (percentile < 95)
		{
			return new Color(0xA3, 0x35, 0xEE);
		}
		if (percentile < 99)
		{
			return new Color(0xFF, 0x80, 0x00);
		}
		return new Color(0xE2, 0x68, 0xA8);
	}

	/** For a kill with a hit the damage calculator says you can't do. */
	public static String mismatch(KillRecord record)
	{
		return "You hit " + record.getMaxHitObserved() + ", above our calculated max of " + record.getMaxHitModel()
			+ ". Setup DPS may be wrong.";
	}

	public static boolean hasLuck(KillRecord record, int minAttacks)
	{
		return record.getAttacksCounted() >= minAttacks;
	}

	public static String twoDecimals(double value)
	{
		return String.format(Locale.ROOT, "%.2f", value);
	}

	public static String oneDecimal(double value)
	{
		return String.format(Locale.ROOT, "%.1f", value);
	}
}
