package com.runeparser.track;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import lombok.Data;

/**
 * One raid run: the total time, each room's split with the running in between, and the boss
 * kills inside it (those are separate {@link KillRecord}s, linked by id).
 */
@Data
public class RaidRecord
{
	private String id;
	/** "Theatre of Blood", "Tombs of Amascut", "Chambers of Xeric" or "The Fractured Archive". */
	private String raid;
	/** "Normal mode", "Hard mode", "Entry mode", "Expert mode", "Challenge Mode"; null if unknown. */
	private String mode;
	/** Tombs of Amascut only. */
	private Integer raidLevel;
	private int teamSize;
	private long timestamp;
	private Integer completionCount;

	/** The game's total time when it gave one, otherwise counted in ticks. */
	private double totalSeconds;
	private boolean officialTotal;
	/**
	 * Some of the run wasn't seen, because the plugin was turned on halfway or you were logged out: it isn't
	 * a full run, so it isn't uploaded.
	 */
	private boolean partial;
	/** Time spent in rooms only, when the game reports it (ToB, ToA). */
	private Double challengeSeconds;

	private List<Split> splits = new ArrayList<>();
	/** Your damage on raid bosses. */
	private int damage;
	/** Ids of the boss kills recorded during the run. */
	private List<String> bossKills = new ArrayList<>();
	/** The website's ticket for this run, see {@link LiveFight}. */
	private String ticket;
	/** Your XP in the combat skills when it started, by the skills' names. */
	private Map<String, Integer> experience;
	/** Until it's uploaded: the ticket can still be on its way when the run is over. */
	private transient LiveFight live;

	/* Filled in by the rankings server */
	private Double rankPercentile;
	private Integer rankPlayers;
	/** Why it has no rank (yet), e.g. "Uploading..."; null once the server answered. */
	private String rankingStatus;
	/** The upload didn't get through and can be sent again. */
	private boolean uploadFailed;
	private Long serverRaidId;
	private Long publicAt;
	private String viewKey;
	private List<String> notRanked;
	private List<String> waiting;
	/** Room name -> percentile of your room time against other players' best. */
	private Map<String, Double> splitPercentiles;

	@Data
	public static class Split
	{
		private String room;
		/** Seconds in the room. */
		private double duration;
		/** Seconds since the start of the raid when the room started and ended. */
		private double start;
		private double end;
		/** Running, prep and waiting between the previous room and this one. */
		private double before;
		/** True when the room time came from the game, false when counted in ticks. */
		private boolean official;
	}
}
