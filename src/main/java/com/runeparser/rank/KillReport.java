package com.runeparser.rank;

import com.runeparser.track.KillRecord;
import com.runeparser.track.TimelineEvent;
import java.util.List;
import java.util.Map;
import lombok.Data;

/**
 * Exactly what is sent to the rankings server for a kill; {@code RuneParserConfig.UPLOAD_CONTENTS} tells
 * the player. No chat and nothing about other players than how many there were, and no name unless the
 * player turned on "Show my name on the rankings": the player is an anonymous id derived from the
 * account hash, so kills from one account can be grouped.
 */
@Data
public class KillReport
{
	/** The kill's own random id, so sending it twice doesn't store it twice. */
	private String clientId;
	/** The raid run it was part of; the run is sent with the same id. */
	private String runId;
	private String playerId;
	/** The player's own name, only with "Show my name on the rankings" on. */
	private String playerName;
	private String pluginVersion;

	private String boss;
	private String mode;
	private String raid;
	private Integer raidLevel;
	private int teamSize;
	private boolean solo;
	/** The game's "Your X kill count is: N" after this kill; null when it didn't say. */
	private Integer killCount;
	/** The website's ticket for this fight, see {@link com.runeparser.track.LiveFight}. */
	private String ticket;
	/** Your XP when it started, only together with your name: the hiscores have to agree with it. */
	private Map<String, Integer> experience;
	/** True for a failed kill, which the server never ranks; not sent for others. */
	private Boolean died;
	/** The percentage of its hitpoints the boss had left when you died. */
	private Integer bossLeft;
	private double durationSeconds;
	private boolean officialDuration;
	private int damage;
	private Double setupDps;
	private Double luckPercentile;

	private String weapon;
	private String style;
	private int attackLevel;
	private int strengthLevel;
	private int rangedLevel;
	private int magicLevel;
	private List<String> prayers;
	private List<String> gear;
	/** How long the server keeps it off the public site, in minutes. */
	private Integer publishAfterMinutes;
	/**
	 * Tick-by-tick events: gear switches, attacks, hits, prayers, supplies, boss hitpoints, what you
	 * carried at the start (inventory, rune pouch, spellbook), and where you and the monsters stood,
	 * except in the Wilderness.
	 */
	private List<TimelineEvent> timeline;

	public static KillReport from(KillRecord record, String playerId, String pluginVersion, boolean includeLuck)
	{
		KillReport report = new KillReport();
		report.setClientId(record.getId());
		report.setRunId(record.getRunId());
		report.setPlayerId(playerId);
		report.setPluginVersion(pluginVersion);
		report.setBoss(record.getBoss());
		report.setMode(record.getMode());
		report.setRaid(record.getRaid());
		report.setRaidLevel(record.getRaidLevel());
		report.setTeamSize(Math.max(1, record.getTeamSize()));
		report.setSolo(record.isSolo());
		report.setKillCount(record.getKillCount());
		report.setTicket(record.getTicket());
		report.setDied(record.isDied() ? true : null);
		report.setBossLeft(record.getBossLeft());
		report.setDurationSeconds(record.getDurationSeconds());
		report.setOfficialDuration(record.isOfficialDuration());
		report.setDamage(record.getDamage());
		report.setSetupDps(record.getSetupDps());
		report.setLuckPercentile(includeLuck ? record.getLuckPercentile() : null);
		report.setWeapon(record.getWeapon());
		report.setStyle(record.getStyle());
		report.setAttackLevel(record.getAttackLevel());
		report.setStrengthLevel(record.getStrengthLevel());
		report.setRangedLevel(record.getRangedLevel());
		report.setMagicLevel(record.getMagicLevel());
		report.setPrayers(record.getPrayers());
		report.setGear(record.getGear());
		report.setTimeline(record.getTimeline());
		return report;
	}
}
