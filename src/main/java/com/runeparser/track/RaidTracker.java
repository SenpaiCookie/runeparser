package com.runeparser.track;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Client;
import net.runelite.api.gameval.VarbitID;
import net.runelite.client.config.RuneScapeProfileType;

/**
 * Follows a raid from its first boss hit or timing message to the completion messages, and turns
 * it into a {@link RaidRecord} with splits for every room and the running in between.
 *
 * The game's own room and total times are used when it sends them; otherwise rooms are timed in
 * ticks from when their message arrived. Client thread only.
 */
@Slf4j
public class RaidTracker
{
	private static final double SECONDS_PER_TICK = 0.6;
	/** Wait for the other completion messages after the first one. */
	private static final int END_GRACE_TICKS = 5;
	/** The longest to wait for the last boss's kill, which is recorded some ticks after it died. */
	private static final int LAST_KILL_TICKS = 30;
	/** The raids that are played entirely in instances, so being outside one means you left. */
	private static final Set<String> INSTANCED = new HashSet<>(Arrays.asList(
		RaidMessages.COX, RaidMessages.TOB, RaidMessages.TOA));
	private static final List<String> TOA_BOSSES = Arrays.asList("Kephri", "Zebak", "Akkha", "Ba-Ba");
	private static final int LEFT_TICKS = 10;
	/** You can go back into the Chambers while your party is still in there, and into any raid after a disconnect. */
	private static final int LEFT_BACK_IN_TICKS = 100;
	/** A raid with no activity for this long was left (teleported out). */
	private static final int ABANDON_TICKS = 3000;
	/** How long an unfinished run waits for you to log in again, and then for you to be seen in it. */
	private static final long LOGGED_OUT_MILLIS = 10 * 60 * 1000;
	private static final int BACK_TICKS = 1000;
	/** A run that starts within this many seconds of the raid's own clock had no other room before it. */
	private static final double FIRST_ROOM_SECONDS = 60;
	private static final int TOB_ROOMS = 6;
	/** The Chambers have at least two floors before Olm. */
	private static final int COX_FLOORS = 2;

	private final Client client;
	private final Consumer<RaidRecord> onRaid;
	/** Called with the raid's name when a run ends without being completed (left, wiped, logged out). */
	private final Consumer<String> onAbandoned;
	/** Called with the raid's name when its first completion message arrives. */
	private final Consumer<String> onCompleted;
	/** Whether a raid boss has died whose kill hasn't been recorded yet. */
	private final BooleanSupplier killPending;
	/** Doesn't stop while you're logged out, which game ticks do. */
	LongSupplier clock = System::currentTimeMillis;
	private Consumer<LiveFight> startListener;
	private Run run;

	public RaidTracker(Client client, Consumer<RaidRecord> onRaid, Consumer<String> onAbandoned, Consumer<String> onCompleted,
		BooleanSupplier killPending)
	{
		this.client = client;
		this.onRaid = onRaid;
		this.onAbandoned = onAbandoned;
		this.onCompleted = onCompleted;
		this.killPending = killPending;
	}

	/** Called when a raid starts, which is when the first thing in it happens. */
	public void setStartListener(Consumer<LiveFight> startListener)
	{
		this.startListener = startListener;
	}

	/** You logged out or hopped: a raid that was completed is recorded, any other goes on if you're back in time. */
	public void reset()
	{
		finishCompleted();
		if (run != null && run.loggedOutMillis == null)
		{
			run.loggedOutMillis = clock.getAsLong();
		}
	}

	/** The first thing that happens after you logged in again: the run goes on, unless it's too late or not yours. */
	private void comeBack()
	{
		if (run == null || run.loggedOutMillis == null)
		{
			return;
		}
		if (run.account != client.getAccountHash() || run.world != RuneScapeProfileType.getCurrent(client)
			|| clock.getAsLong() - run.loggedOutMillis > LOGGED_OUT_MILLIS)
		{
			abandon();
			return;
		}
		int tick = client.getTickCount();
		run.loggedOutMillis = null;
		run.wasLoggedOut = true;
		run.comingBack = true;
		run.lastEventTick = tick;
		run.lastInsideTick = tick;
	}

	/** Records a completed raid now instead of waiting for more messages about it. */
	public void finishCompleted()
	{
		if (run != null && run.endTick != null)
		{
			finish();
		}
	}

	private void abandon()
	{
		Run r = run;
		run = null;
		log.debug("{} run ended without being completed", r.raid);
		onAbandoned.accept(r.raid);
	}

	/** A raid boss was hit; starts the run if it hasn't started. */
	public void onRaidActivity(String raid)
	{
		comeBack();
		Run r = runFor(raid);
		if (r != null)
		{
			seen(r);
			readRaidState(r);
		}
	}

	private void seen(Run r)
	{
		r.lastEventTick = client.getTickCount();
		r.comingBack = false;
	}

	/** A boss kill inside a raid finished. */
	public void onBossKill(KillRecord kill)
	{
		comeBack();
		Run r = runFor(kill.getRaid());
		if (r == null)
		{
			return;
		}
		r.damage += kill.getDamage();
		r.bossKills.add(kill.getId());
		r.teamSize = Math.max(r.teamSize, kill.getTeamSize());
		if (r.mode == null)
		{
			r.mode = kill.getMode();
		}
		seen(r);
	}

	public void onChatMessage(String text)
	{
		comeBack();
		String started = RaidMessages.parseChallengeStarted(text);
		if (started != null)
		{
			startAgainIfDone(started, null);
		}

		RaidMessages.Split split = RaidMessages.parseSplit(text);
		if (split != null)
		{
			String raid = split.getRaid() != null ? split.getRaid() : (run != null ? run.raid : null);
			if (run != null && run.raid.equals(raid))
			{
				startAgainIfDone(split.getRoom(), split.getTotal());
			}
			Run r = runFor(raid);
			if (r != null)
			{
				r.splits.add(new SplitEvent(split.getRoom(), split.getDuration(), split.getTotal(), client.getTickCount()));
				if (split.getMode() != null)
				{
					r.mode = split.getMode();
				}
				seen(r);
				readRaidState(r);
			}
		}

		RaidMessages.Completion completion = RaidMessages.parseCompletion(text);
		if (completion != null)
		{
			Run r = run;
			if (r == null || !r.raid.equals(completion.getRaid()))
			{
				// Late messages about a run that's already recorded, or nothing of the raid was seen
				return;
			}
			if (completion.getSeconds() != null)
			{
				if (completion.isTotal())
				{
					r.total = completion.getSeconds();
				}
				else
				{
					r.challenge = completion.getSeconds();
				}
			}
			if (completion.getTeamSize() != null)
			{
				r.teamSize = completion.getTeamSize();
			}
			if (completion.getMode() != null)
			{
				r.mode = completion.getMode();
			}
			if (completion.getCount() != null)
			{
				r.count = completion.getCount();
			}
			seen(r);
			readRaidState(r);
			if (r.endTick == null)
			{
				r.endTick = client.getTickCount();
				onCompleted.accept(r.raid);
			}
		}
	}

	/**
	 * Every room is done once per raid, and the raid's clock only goes up: when a room starts or ends again or
	 * the clock went back, this is a new raid and the last one was left.
	 *
	 * @param total the raid's clock when the room ended, or null
	 */
	private void startAgainIfDone(String room, Double total)
	{
		if (run == null || run.endTick != null)
		{
			return;
		}
		for (SplitEvent done : run.splits)
		{
			if (done.room.equals(room) || total != null && done.total != null && total < done.total)
			{
				String raid = run.raid;
				log.debug("\"{}\" again or too early: this is a new {} run", room, raid);
				abandon();
				runFor(raid);
				return;
			}
		}
	}

	public void onGameTick()
	{
		comeBack();
		if (run == null)
		{
			return;
		}
		int tick = client.getTickCount();
		if (run.endTick != null)
		{
			int waited = tick - run.endTick;
			if (waited >= END_GRACE_TICKS && (waited >= LAST_KILL_TICKS || !killPending.getAsBoolean()))
			{
				finish();
			}
		}
		else if (hasLeft(tick) || tick - run.lastEventTick > (run.comingBack ? BACK_TICKS : ABANDON_TICKS))
		{
			abandon();
		}
	}

	private boolean hasLeft(int tick)
	{
		if (!INSTANCED.contains(run.raid))
		{
			return false;
		}
		if (client.getTopLevelWorldView().isInstance())
		{
			run.lastInsideTick = tick;
			run.comingBack = false;
		}
		boolean backIn = run.comingBack || RaidMessages.COX.equals(run.raid);
		return tick - run.lastInsideTick > (backIn ? LEFT_BACK_IN_TICKS : LEFT_TICKS);
	}

	private Run runFor(String raid)
	{
		if (raid == null)
		{
			return null;
		}
		if (run != null && !run.raid.equals(raid))
		{
			if (run.endTick != null)
			{
				finish();
			}
			else
			{
				log.debug("Started {} while a {} run was unfinished; dropping it", raid, run.raid);
				abandon();
			}
		}
		if (run == null)
		{
			run = new Run(raid, client.getTickCount(), clock.getAsLong(), client.getAccountHash(),
				RuneScapeProfileType.getCurrent(client), LiveFight.start(client, raid));
			if (startListener != null)
			{
				startListener.accept(run.live);
			}
		}
		return run;
	}

	/** Party size, Challenge Mode and raid level from the game, while we're still inside the raid. */
	private void readRaidState(Run r)
	{
		if (RaidMessages.COX.equals(r.raid))
		{
			int party = client.getVarbitValue(VarbitID.RAIDS_CLIENT_PARTYSIZE);
			if (party > 0)
			{
				r.teamSize = Math.max(r.teamSize, party);
			}
			if (client.getVarbitValue(VarbitID.RAIDS_CHALLENGE_MODE) == 1)
			{
				r.mode = "Challenge Mode";
			}
		}
		else if (RaidMessages.TOA.equals(r.raid))
		{
			int level = client.getVarbitValue(VarbitID.TOA_CLIENT_RAID_LEVEL);
			if (level > 0 || r.raidLevel == null)
			{
				r.raidLevel = level;
			}
		}
	}

	private void finish()
	{
		Run r = run;
		run = null;
		RaidRecord record = new RaidRecord();
		record.setId(UUID.randomUUID().toString());
		record.setRaid(r.raid);
		record.setMode(r.mode != null ? r.mode : defaultMode(r.raid));
		record.setRaidLevel(r.raidLevel);
		record.setTeamSize(Math.max(1, r.teamSize));
		record.setTimestamp(r.startMillis);
		record.setCompletionCount(r.count);
		record.setLive(r.live);
		record.setExperience(r.live.experienceByName());
		record.setChallengeSeconds(r.challenge);
		record.setDamage(r.damage);
		record.setBossKills(r.bossKills);

		double tickSeconds = Math.max(1, r.endTick - r.startTick) * SECONDS_PER_TICK;
		double total = r.total != null ? r.total : r.challenge != null ? r.challenge : tickSeconds;
		record.setOfficialTotal(r.total != null || r.challenge != null);
		record.setTotalSeconds(total);
		record.setSplits(splits(r, total));
		// Ticks don't count while you're logged out, so then only the game's own time will do
		record.setPartial(!sawAllOf(r.raid, r.splits) || r.wasLoggedOut && !record.isOfficialTotal());

		log.debug("{} run finished: {}", r.raid, record);
		onRaid.accept(record);
	}

	/**
	 * Whether the rooms are a full run, and not what was left of one when the plugin was turned on or you were back
	 * from a disconnect. The end isn't looked at: this is for runs with a completion message.
	 */
	static boolean sawAllOf(String raid, List<SplitEvent> rooms)
	{
		if (rooms.isEmpty())
		{
			return false;
		}
		switch (raid)
		{
			case RaidMessages.TOB:
				return rooms.size() >= TOB_ROOMS;
			case RaidMessages.COX:
				return rooms.get(0).room.equals("Upper level") && rooms.size() >= COX_FLOORS;
			case RaidMessages.TOA:
				// The paths can be done in any order, but each has its boss
				return rooms.stream().map(done -> done.room).collect(Collectors.toSet()).containsAll(TOA_BOSSES);
			default:
				// The Fractured Archive doesn't always have the same rooms, but its messages have the raid's clock
				SplitEvent first = rooms.get(0);
				return first.room.equals("Archive Guardian")
					|| first.total != null && first.duration != null && first.total - first.duration < FIRST_ROOM_SECONDS;
		}
	}

	static List<RaidRecord.Split> buildSplits(List<SplitEvent> events, int startTick, double total, String raid)
	{
		List<RaidRecord.Split> splits = new ArrayList<>();
		double previousEnd = 0;
		for (SplitEvent event : events)
		{
			double end = event.total != null ? event.total : (event.tick - startTick) * SECONDS_PER_TICK;
			double start = event.duration != null ? end - event.duration : previousEnd;
			RaidRecord.Split split = new RaidRecord.Split();
			split.setRoom(event.room);
			split.setDuration(Math.max(0, end - start));
			split.setStart(start);
			split.setEnd(end);
			split.setBefore(Math.max(0, start - previousEnd));
			split.setOfficial(event.duration != null);
			splits.add(split);
			previousEnd = end;
		}
		if (RaidMessages.COX.equals(raid) && total > previousEnd + 1)
		{
			// The CoX floors are announced; Olm is what's left until the raid completes
			RaidRecord.Split olm = new RaidRecord.Split();
			olm.setRoom("Great Olm");
			olm.setStart(previousEnd);
			olm.setEnd(total);
			olm.setDuration(total - previousEnd);
			olm.setOfficial(false);
			splits.add(olm);
		}
		return splits;
	}

	private static List<RaidRecord.Split> splits(Run r, double total)
	{
		return buildSplits(r.splits, r.startTick, total, r.raid);
	}

	private static String defaultMode(String raid)
	{
		return RaidMessages.TFA.equals(raid) ? null : "Normal mode";
	}

	static final class SplitEvent
	{
		final String room;
		final Double duration;
		final Double total;
		final int tick;

		SplitEvent(String room, Double duration, Double total, int tick)
		{
			this.room = room;
			this.duration = duration;
			this.total = total;
			this.tick = tick;
		}
	}

	private static final class Run
	{
		final String raid;
		final int startTick;
		final long startMillis;
		/** Who is in it: another account that logs in doesn't go on with this run. */
		final long account;
		final RuneScapeProfileType world;
		final LiveFight live;
		/** When you logged out of it, or null while you're logged in. */
		Long loggedOutMillis;
		boolean wasLoggedOut;
		/** You logged in again, but weren't seen in the raid since. */
		boolean comingBack;
		int lastEventTick;
		/** The last tick you were in an instance. */
		int lastInsideTick;
		/** When the first completion message arrived. */
		Integer endTick;
		String mode;
		Integer raidLevel;
		int teamSize;
		Double total;
		Double challenge;
		Integer count;
		int damage;
		final List<SplitEvent> splits = new ArrayList<>();
		final List<String> bossKills = new ArrayList<>();

		Run(String raid, int startTick, long startMillis, long account, RuneScapeProfileType world, LiveFight live)
		{
			this.raid = raid;
			this.startTick = startTick;
			this.startMillis = startMillis;
			this.account = account;
			this.world = world;
			this.live = live;
			this.lastEventTick = startTick;
			this.lastInsideTick = startTick;
		}
	}
}
