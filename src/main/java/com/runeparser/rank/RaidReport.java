package com.runeparser.rank;

import com.runeparser.track.RaidRecord;
import java.util.ArrayList;
import java.util.List;
import lombok.Data;

/**
 * What is sent to the rankings server for a raid run.
 */
@Data
public class RaidReport
{
	/** The run's own random id, so sending it twice doesn't store it twice. Its kills carry it too. */
	private String clientId;
	private String playerId;
	/** The player's own name, only with "Show my name on the rankings" on. */
	private String playerName;
	private String pluginVersion;
	private String raid;
	private String mode;
	private Integer raidLevel;
	private int teamSize;
	private double totalSeconds;
	private boolean officialTotal;
	private Double challengeSeconds;
	private int damage;
	/** How long the server keeps it off the public site, in minutes. */
	private Integer publishAfterMinutes;
	private List<SplitReport> splits = new ArrayList<>();

	@Data
	public static class SplitReport
	{
		private String room;
		private double duration;
		private double before;
		private boolean official;
	}

	public static RaidReport from(RaidRecord record, String playerId, String pluginVersion)
	{
		RaidReport report = new RaidReport();
		report.setClientId(record.getId());
		report.setPlayerId(playerId);
		report.setPluginVersion(pluginVersion);
		report.setRaid(record.getRaid());
		report.setMode(record.getMode());
		report.setRaidLevel(record.getRaidLevel());
		report.setTeamSize(record.getTeamSize());
		report.setTotalSeconds(record.getTotalSeconds());
		report.setOfficialTotal(record.isOfficialTotal());
		report.setChallengeSeconds(record.getChallengeSeconds());
		report.setDamage(record.getDamage());
		for (RaidRecord.Split split : record.getSplits())
		{
			SplitReport s = new SplitReport();
			s.setRoom(split.getRoom());
			s.setDuration(split.getDuration());
			s.setBefore(split.getBefore());
			s.setOfficial(split.isOfficial());
			report.getSplits().add(s);
		}
		return report;
	}
}
