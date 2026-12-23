package com.runeparser.track;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.Value;

/**
 * Reads the game's own raid timing messages (tags already removed):
 * <ul>
 * <li>ToB: "Wave 'Xarpus' (Normal Mode) complete!Duration: 1:45.00Total: 12:10.20"</li>
 * <li>ToA: "Challenge complete: Path of Het. Duration: 2:30.00. Total: 10:22.80"</li>
 * <li>CoX: "Upper level complete! Duration: 7:21 Total: 7:21"</li>
 * <li>Completion: "Congratulations - your raid is complete!Team size: 3 players Duration: 25:43",
 * "Theatre of Blood total completion time: 20:10.20", and "Your completed Theatre of Blood count is: 12."</li>
 * </ul>
 * The formats come from RuneLite's and Plugin Hub plugins' parsers; anything that doesn't match
 * is ignored, and the raid falls back to timing by game ticks.
 */
public final class RaidMessages
{
	public static final String COX = "Chambers of Xeric";
	public static final String TOB = "Theatre of Blood";
	public static final String TOA = "Tombs of Amascut";
	public static final String TFA = "The Fractured Archive";

	/** ToA and the Fractured Archive word their room messages the same way; these tell them apart. */
	private static final Set<String> TOA_ROOMS = new HashSet<>(Arrays.asList(
		"Kephri", "Zebak", "Akkha", "Ba-Ba", "The Wardens", "Wardens"));
	private static final Set<String> TFA_ROOMS = new HashSet<>(Arrays.asList(
		"Archive Guardian", "Ezekiel", "Bork", "Bork and the Smorks", "Moia", "Dreadnoth the Jellied", "The Dagon'hai",
		"Dagon'hai", "Xarth", "Ocellus"));

	private static final String TIME = "(\\d+(?::\\d+){1,2}(?:\\.\\d+)?)";
	private static final Pattern TOB_WAVE = Pattern.compile(
		"Wave '(.+?)' \\((\\w+) Mode\\) complete!\\s*(?:Duration: ?" + TIME + ")?(?:.*?Total: ?" + TIME + ")?");
	private static final Pattern TOA_CHALLENGE = Pattern.compile(
		"Challenge complete: (.+?)\\.(?:\\s*Duration: ?" + TIME + ")?(?:.*?Total: ?" + TIME + ")?");
	/** ToA and the Fractured Archive: "Challenge started: Archive Guardian." when a room (or a retry of it) starts. */
	private static final Pattern CHALLENGE_STARTED = Pattern.compile("Challenge started: (.+?)\\.?$");
	private static final Pattern COX_LEVEL = Pattern.compile(
		"(\\w+) level complete!\\s*(?:Duration: ?" + TIME + ")?(?:.*?Total: ?" + TIME + ")?");
	private static final Pattern COX_DONE = Pattern.compile(
		"Congratulations - your raid is complete!\\s*Team size: ?(Solo|\\d+)[^D]*Duration: ?" + TIME);
	private static final Pattern RAID_TIME = Pattern.compile(
		"(Theatre of Blood|Tombs of Amascut)(?:: ([\\w ]+?) Mode)? (total |challenge )?completion time: ?" + TIME);
	private static final Pattern TFA_TIME = Pattern.compile("The Fractured Archive: Total completion time: ?" + TIME);
	private static final Pattern RAID_COUNT = Pattern.compile(
		"Your completed (Chambers of Xeric|Theatre of Blood|Tombs of Amascut|Fractured Archive)(?::? ?([\\w ]+?)(?: Mode)?)? count is: ?([\\d,]+)");

	private RaidMessages()
	{
	}

	/** A room, path or floor finished. */
	@Value
	public static class Split
	{
		String raid;
		String room;
		/** Normalized, e.g. "Hard mode"; null if the message doesn't say. */
		String mode;
		/** Official room time in seconds; null if the message has none. */
		Double duration;
		/** Official time since the raid started, in seconds; null if the message has none. */
		Double total;
	}

	/** The raid finished, or one of its finishing messages arrived. */
	@Value
	public static class Completion
	{
		String raid;
		String mode;
		Integer teamSize;
		/** Seconds; null for the completion count message. */
		Double seconds;
		/** True when the time includes the running between rooms (CoX and "total completion time"). */
		boolean total;
		/** From "Your completed ... count is". */
		Integer count;
	}

	public static Split parseSplit(String text)
	{
		Matcher m = TOB_WAVE.matcher(text);
		if (m.find())
		{
			return new Split(TOB, m.group(1), normalizeMode(m.group(2)), seconds(m.group(3)), seconds(m.group(4)));
		}
		m = TOA_CHALLENGE.matcher(text);
		if (m.find())
		{
			return new Split(challengeRaid(m.group(1)), m.group(1), null, seconds(m.group(2)), seconds(m.group(3)));
		}
		m = COX_LEVEL.matcher(text);
		if (m.find())
		{
			return new Split(COX, m.group(1) + " level", null, seconds(m.group(2)), seconds(m.group(3)));
		}
		return null;
	}

	/** The room in a "Challenge started: X." message, or null. */
	public static String parseChallengeStarted(String text)
	{
		Matcher m = CHALLENGE_STARTED.matcher(text.trim());
		return m.find() ? m.group(1).trim() : null;
	}

	public static Completion parseCompletion(String text)
	{
		Matcher m = COX_DONE.matcher(text);
		if (m.find())
		{
			int team = "Solo".equals(m.group(1)) ? 1 : Integer.parseInt(m.group(1));
			return new Completion(COX, null, team, seconds(m.group(2)), true, null);
		}
		m = TFA_TIME.matcher(text);
		if (m.find())
		{
			return new Completion(TFA, null, null, seconds(m.group(1)), true, null);
		}
		m = RAID_TIME.matcher(text);
		if (m.find())
		{
			boolean total = m.group(3) != null && m.group(3).startsWith("total");
			return new Completion(m.group(1), normalizeMode(m.group(2)), null, seconds(m.group(4)), total, null);
		}
		m = RAID_COUNT.matcher(text);
		if (m.find())
		{
			String raid = "Fractured Archive".equals(m.group(1)) ? TFA : m.group(1);
			return new Completion(raid, normalizeMode(m.group(2)), null, null, false,
				Integer.parseInt(m.group(3).replace(",", "")));
		}
		return null;
	}

	// "path" too, so "Path of Het" matches the Path of Het fight but not the Path of Apmeken one
	private static final Set<String> FILLER_WORDS = new HashSet<>(Arrays.asList("the", "of", "and", "a", "path"));

	/** What the Theatre of Blood calls its last room. */
	private static final String VERZIK_ROOM = "The Final Challenge";
	private static final String VERZIK = "Verzik Vitur";

	/**
	 * Whether a room's message is about this boss: "Bork" for "Bork and the Smorks", "The Nylocas" for
	 * "Nylocas Vasilias", "Moia" for "Moia", "Path of Het" for the Path of Het room.
	 */
	public static boolean roomIsBoss(String room, String boss)
	{
		if (room == null || boss == null)
		{
			return false;
		}
		if (VERZIK_ROOM.equals(room))
		{
			return VERZIK.equals(boss);
		}
		Set<String> roomWords = words(room);
		roomWords.removeAll(FILLER_WORDS);
		for (String word : words(boss))
		{
			if (roomWords.contains(word))
			{
				return true;
			}
		}
		return false;
	}

	private static Set<String> words(String text)
	{
		Set<String> words = new HashSet<>(Arrays.asList(text.toLowerCase(Locale.ROOT).split("[^a-z'\\-]+")));
		words.remove("");
		return words;
	}

	/**
	 * Which raid a "Challenge complete" room belongs to.
	 *
	 * @return null when the room name doesn't say; the current raid decides then
	 */
	static String challengeRaid(String room)
	{
		if (room.startsWith("Path of") || TOA_ROOMS.contains(room))
		{
			return TOA;
		}
		if (TFA_ROOMS.contains(room))
		{
			return TFA;
		}
		return null;
	}

	/** "Hard" / "Hard Mode" -> "Hard mode", "Story" -> "Entry mode", "Challenge Mode" stays. */
	static String normalizeMode(String mode)
	{
		if (mode == null || mode.trim().isEmpty())
		{
			return null;
		}
		String m = mode.trim().toLowerCase(Locale.ROOT).replace(" mode", "");
		switch (m)
		{
			case "challenge":
				return "Challenge Mode";
			case "story":
			case "entry":
				return "Entry mode";
			case "hard":
				return "Hard mode";
			case "expert":
				return "Expert mode";
			case "normal":
				return "Normal mode";
			default:
				return mode.trim();
		}
	}

	private static Double seconds(String time)
	{
		return time == null ? null : DurationParser.parseSeconds(time);
	}
}
