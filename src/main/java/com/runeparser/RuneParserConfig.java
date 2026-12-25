package com.runeparser;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.ConfigSection;
import net.runelite.client.config.Range;

@ConfigGroup(RuneParserConfig.GROUP)
public interface RuneParserConfig extends Config
{
	String GROUP = "runeparser";
	String UPLOAD_KEY = "uploadKills";
	String UPLOAD_FAILED_KEY = "uploadFailedKills";
	String SHOW_NAME_KEY = "showName";
	String PUBLISH_DELAY_KEY = "publishDelay";
	String SERVER_KEY = "serverUrl";
	/** RuneLite's required wording for features that talk to a third-party server. */
	String UPLOAD_WARNING = "This feature submits your IP address to a 3rd-party server not controlled or verified by RuneLite developers";
	/** What's sent when rankings are on, for the setting and the side panel's question. */
	String UPLOAD_CONTENTS = "For every kill and raid: the boss, your kill count, time and damage, your gear, inventory,<br>"
		+ "rune pouch, quiver, spellbook, levels and prayers, and a tick-by-tick timeline of your attacks,<br>"
		+ "supplies, what the boss sent at you, the shape of the room, and where you both stood (never in the Wilderness).<br>"
		+ "Your account is only an anonymous id, unless you also choose to show your name. With your name, your XP in the combat<br>"
		+ "skills is sent too, to check it against the hiscores. The website is told when a fight starts, as only kills sent right after<br>"
		+ "the fight are ranked. Nothing about other players is sent except how many there were.";
	/** The tiles the replay marks, as last chosen in its window. */
	String REPLAY_TILES_KEY = "replayTiles";
	/** Set once the plugin has pointed out the rankings switch in chat. */
	String RANKINGS_HINT_KEY = "rankingsHintShown";

	@ConfigSection(
		name = "Website (optional)",
		description = "Watch your kills back as a replay, see what to do better, and compare with other players if you want to",
		position = 10
	)
	String rankingsSection = "rankings";

	@ConfigItem(
		keyName = "chatSummary",
		name = "Chat summary",
		description = "Post your time, damage and luck in the chatbox after each kill. The side panel has the rest",
		position = 1
	)
	default boolean chatSummary()
	{
		return true;
	}

	@ConfigItem(
		keyName = "minAttacks",
		name = "Minimum attacks for luck",
		description = "Only show luck when at least this many of your attacks could be calculated",
		position = 2
	)
	@Range(min = 1, max = 200)
	default int minAttacks()
	{
		return 5;
	}

	@ConfigItem(
		keyName = "onSlayerTask",
		name = "On slayer task",
		description = "Count the black mask / slayer helmet bonus. The plugin can't read your task yet.",
		position = 3
	)
	default boolean onSlayerTask()
	{
		return false;
	}

	@ConfigItem(
		keyName = "blowpipeDart",
		name = "Blowpipe darts",
		description = "The darts in your blowpipe. The client doesn't show them to plugins. Wrong darts give a wrong setup DPS.",
		position = 4
	)
	default BlowpipeDart blowpipeDart()
	{
		return BlowpipeDart.DRAGON;
	}

	@ConfigItem(
		keyName = "historySize",
		name = "Kills to keep",
		description = "How many recent kills to keep in the side panel, and as many failed ones",
		position = 5
	)
	@Range(min = 10, max = 200)
	default int historySize()
	{
		return 50;
	}

	@ConfigItem(
		keyName = UPLOAD_KEY,
		name = "Send my kills to the website",
		description = "Send your kills and raids to the RuneParser website, where you can watch them back as a replay,<br>"
			+ "see what cost you time and damage, and compare with other players.<br>" + UPLOAD_CONTENTS,
		warning = UPLOAD_WARNING,
		position = 11,
		section = rankingsSection
	)
	default boolean uploadKills()
	{
		return false;
	}

	@ConfigItem(
		keyName = UPLOAD_FAILED_KEY,
		name = "Send failed kills too",
		description = "Also send the fights you died in, to watch back what went wrong. Once they're public they show on your own page<br>"
			+ "on the website, never in the rankings. While this is off they stay on this computer, and you can<br>"
			+ "send a single one yourself from the side panel. Does nothing while \"Send my kills to the website\" is off",
		warning = UPLOAD_WARNING,
		position = 12,
		section = rankingsSection
	)
	default boolean uploadFailedKills()
	{
		return false;
	}

	@ConfigItem(
		keyName = SHOW_NAME_KEY,
		name = "Show my name on the rankings",
		description = "Join the rankings, which only list players who show their name. Your RuneScape name is then sent "
			+ "with your kills and raids, and it shows once your levels fit the official hiscores for it. Only your own name is ever sent. "
			+ "Your earlier uploads get your name too. To hide it, turn this off and upload one more kill; your "
			+ "kills are then kept but not ranked",
		warning = UPLOAD_WARNING,
		position = 13,
		section = rankingsSection
	)
	default boolean showName()
	{
		return false;
	}

	@ConfigItem(
		keyName = PUBLISH_DELAY_KEY,
		name = "Hide new kills for",
		description = "How long other players can't see a new kill on the website, so nobody knows what you are fighting "
			+ "right now. You can open it yourself right away, and publish it sooner, from the side panel. "
			+ "Wilderness kills wait at least 6 hours",
		position = 14,
		section = rankingsSection
	)
	default PublishDelay publishDelay()
	{
		return PublishDelay.ONE_HOUR;
	}

	@ConfigItem(
		keyName = SERVER_KEY,
		name = "Website address",
		description = "The website your kills are sent to. There's no public one yet, so this is one that runs on this computer.<br>"
			+ "Any other address must start with https://",
		warning = UPLOAD_WARNING,
		position = 15,
		section = rankingsSection
	)
	default String serverUrl()
	{
		// There's no public server yet: this is one run on your own computer
		return "http://localhost:8080";
	}
}
