package com.runeparser.track;

import java.util.List;
import java.util.Map;
import lombok.Data;

/**
 * One finished kill: time, damage, the setup used, how lucky it was, and (once the rankings
 * server answers) how it compares with other players. Or a failed one, where you died.
 */
@Data
public class KillRecord
{
	private String id;
	private String boss;
	/** Difficulty the kill is ranked in ("Awakened", "Hard mode", "Challenge Mode"...); null if none. */
	private String mode;
	/** The raid this boss was part of; null outside raids. */
	private String raid;
	/** The completed raid run it belongs to ({@link RaidRecord#getId()}); null until the raid is completed. */
	private String runId;
	/** Tombs of Amascut raid level. */
	private Integer raidLevel;
	private long timestamp;
	private Integer killCount;
	/** A failed kill: you died, alone. It's never ranked and doesn't count as a kill. */
	private boolean died;
	/** The percentage of its hitpoints the boss had left when you died; null when it isn't known. */
	private Integer bossLeft;

	/* Performance */
	private double durationSeconds;
	/** True when the duration came from the game's own "Fight duration" message. */
	private boolean officialDuration;
	/** No other player attacked the boss. */
	private boolean solo;
	/** You plus the other players seen attacking the boss. */
	private int teamSize;
	/** All of your hitsplats on the boss (poison and venom aren't included). */
	private int damage;
	private int othersDamage;
	private double dps;
	/**
	 * The DPS your gear, stats and prayers average if you attack on cooldown with average luck.
	 * Rankings compare you with players whose setup DPS is close to yours. Null when less than half
	 * of your attacks could be calculated.
	 */
	private Double setupDps;
	/** What it cost you; null until it's counted, and for a kill without a timeline. */
	private Tally tally;

	/* Luck over the attacks we could calculate */
	private int attacksCounted;
	private int specialAttacks;
	private int unsupportedAttacks;
	private int ambiguousAttacks;
	private Map<String, Integer> unsupportedReasons;
	private int luckDamage;
	private double luckExpectedDamage;
	private double luckPercentile;
	private int hits;
	private int rolls;
	private double expectedHits;
	private double accuracyPercentile;
	private double damageRollPercentile;
	private int maxHitObserved;
	private int maxHitModel;
	private boolean modelMismatch;

	/* Setup of the most used weapon */
	private String weapon;
	private String style;
	private int attackLevel;
	private int strengthLevel;
	private int rangedLevel;
	private int magicLevel;
	private List<String> prayers;
	private List<String> gear;

	/** A Wilderness boss: no positions were recorded, and the kill stays hidden longer. */
	private boolean wilderness;
	/** A ToA puzzle path, not a boss: its time is ranked with the raid, not here. */
	private boolean room;

	/* Filled in by the rankings server; null until then */
	private Double rankPercentile;
	private Integer rankPlayers;
	private Double bracketPercentile;
	private Integer bracketPlayers;
	/** Why it has no rank (yet), e.g. "Uploading..."; null once the server answered. */
	private String rankingStatus;
	/** The upload didn't get through and can be sent again. */
	private boolean uploadFailed;
	/** A failed kill that was only kept here, as you chose; you can still send it by hand. */
	private boolean sendable;
	/** The kill's id on the rankings server, for linking to its page. */
	private Long serverKillId;
	/** Unix time (seconds) the kill shows on the public site; null when it already did or is unknown. */
	private Long publicAt;
	/** Opens the kill on the site while it's hidden. */
	private String viewKey;
	/** Why the server stores the kill without ranking it; null or empty when it's ranked. */
	private List<String> notRanked;
	/** What it was waiting for before it counts, when it was uploaded. */
	private List<String> waiting;

	/* Tick-by-tick timeline. Saved to its own file, so it's transient here (kept out of the config). */
	private int timelineEvents;
	/** The website's ticket for this fight, see {@link LiveFight}. */
	private String ticket;
	/** Your XP in the combat skills when it started, by the skills' names. */
	private Map<String, Integer> experience;
	/** Until it's uploaded: the ticket can still be on its way when the fight is over. */
	private transient LiveFight live;
	private transient List<TimelineEvent> timeline;
	/** What you and the boss looked like, for the 3D replay. Saved next to the timeline and never uploaded. */
	private transient List<LookEvent> looks;
}
