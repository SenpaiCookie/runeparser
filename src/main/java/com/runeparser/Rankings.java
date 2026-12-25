package com.runeparser;

import com.runeparser.calc.MonsterRepository;
import com.runeparser.rank.DeletedData;
import com.runeparser.rank.KillReport;
import com.runeparser.rank.PublishResult;
import com.runeparser.rank.RaidRankingResult;
import com.runeparser.rank.RaidReport;
import com.runeparser.rank.RankingClient;
import com.runeparser.rank.RankingResult;
import com.runeparser.rank.UploadToken;
import com.runeparser.track.ImpossibleHits;
import com.runeparser.track.KillHistory;
import com.runeparser.track.KillRecord;
import com.runeparser.track.LiveFight;
import com.runeparser.track.RaidHistory;
import com.runeparser.track.RaidRecord;
import com.runeparser.track.TimelineStore;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Client;
import net.runelite.api.Player;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.config.RuneScapeProfileType;
import net.runelite.client.util.Filepath;
import net.runelite.client.util.LinkBrowser;
import net.runelite.client.util.Text;
import okhttp3.HttpUrl;

/**
 * Uploads kills and raid runs while the player has rankings on, and keeps their records up to date with
 * the server's answers. Raids only count as full runs, so raid kills wait until their raid is completed.
 *
 * Everything runs on the client thread; the server's answers are moved there.
 */
@Slf4j
@RequiredArgsConstructor
class Rankings
{
	private static final String OFF = "Not sent to the website";
	/** What {@link #OFF} was in records saved by earlier versions. */
	private static final Set<String> OLD_OFF = Set.of("Rankings off", "Not uploaded (rankings were off)");
	private static final String FAILED_KEPT = "Only on this computer";
	private static final String OTHER_WORLD = "Not uploaded: not a normal world";
	private static final String UNKNOWN_BOSS = "Not uploaded: unknown boss";
	private static final String UPLOADING = "Uploading...";
	/** What {@link #UPLOADING} was in records saved by earlier versions. */
	private static final String OLD_UPLOADING = "Ranking...";
	private static final String INTERRUPTED = "Upload interrupted";
	private static final String WAITING_FOR_RAID = "Uploads when the raid is completed";
	private static final String RAID_NOT_COMPLETED = "Raid not completed: not uploaded";
	private static final String PARTIAL_RAID = "Not a full run: not uploaded";
	private static final String DELETED = "Deleted from the website";
	private static final String TURN_ON_FIRST = "the website is off, turn it on first";
	/** This account's secret for uploading, in its RuneLite profile. */
	private static final String SECRET_KEY = "uploadSecret";

	private final Client client;
	private final ClientThread clientThread;
	private final ConfigManager configManager;
	private final RuneParserConfig config;
	private final RankingClient server;
	private final MonsterRepository monsters;
	private final TimelineStore timelines;
	private final KillHistory kills;
	private final RaidHistory raids;
	private final ChatLines chat;
	/** Saves the kills or the raids and shows them in the side panel again. */
	private final Runnable onKillsChanged;
	private final Runnable onRaidsChanged;

	private final List<KillRecord> waitingForRaid = new ArrayList<>();
	/** The plugin was stopped: answers that still come in are ignored. */
	private volatile boolean stopped;

	void stop()
	{
		stopped = true;
	}

	/**
	 * After loading saved records: uploads that were under way when the client closed never got an answer. Kills
	 * whose raid is still going on, because you only logged out for a moment, go on waiting for it.
	 */
	void settleInterrupted()
	{
		for (KillRecord kill : kills.snapshot())
		{
			if (wasUploading(kill.getRankingStatus()))
			{
				kill.setRankingStatus(INTERRUPTED);
				kill.setUploadFailed(true);
			}
			else if (WAITING_FOR_RAID.equals(kill.getRankingStatus()) && !keepWaiting(kill))
			{
				kill.setRankingStatus(RAID_NOT_COMPLETED);
			}
			else if (isOldOff(kill.getRankingStatus()))
			{
				kill.setRankingStatus(OFF);
			}
		}
		for (RaidRecord run : raids.snapshot())
		{
			if (wasUploading(run.getRankingStatus()))
			{
				run.setRankingStatus(INTERRUPTED);
				run.setUploadFailed(true);
			}
			else if (isOldOff(run.getRankingStatus()))
			{
				run.setRankingStatus(OFF);
			}
		}
	}

	private static boolean wasUploading(String saved)
	{
		return UPLOADING.equals(saved) || OLD_UPLOADING.equals(saved);
	}

	private static boolean isOldOff(String saved)
	{
		return saved != null && OLD_OFF.contains(saved);
	}

	/** Puts a kill that was loaded again in the place of the same one that is waiting for its raid, if it is. */
	private boolean keepWaiting(KillRecord loaded)
	{
		for (int i = 0; i < waitingForRaid.size(); i++)
		{
			KillRecord waiting = waitingForRaid.get(i);
			if (waiting.getId() != null && waiting.getId().equals(loaded.getId()))
			{
				loaded.setTimeline(waiting.getTimeline());
				loaded.setLooks(waiting.getLooks());
				waitingForRaid.set(i, loaded);
				return true;
			}
		}
		return false;
	}

	/** The player cleared the saved kills. */
	void forgetWaiting()
	{
		waitingForRaid.clear();
	}

	/**
	 * Why nothing is uploaded, or null when it is. Leagues, Deadman and beta worlds are other games as far as
	 * rankings go, and RuneLite keeps other settings (and so another upload secret) for them.
	 */
	private String notUploaded()
	{
		return !config.uploadKills() ? OFF : isNormalWorld() ? null : OTHER_WORLD;
	}

	private String notUploaded(KillRecord kill)
	{
		String why = notUploaded();
		if (why == null && !monsters.isKnownBoss(kill.getBoss()))
		{
			return UNKNOWN_BOSS;
		}
		return why == null && kill.isDied() && !config.uploadFailedKills() ? FAILED_KEPT : why;
	}

	/** Whether a new kill is a failed one that isn't sent by itself, but can be when the player wants to. */
	boolean isLeftToYou(KillRecord kill)
	{
		String why = kill.isDied() && monsters.isKnownBoss(kill.getBoss()) ? notUploaded(kill) : null;
		return FAILED_KEPT.equals(why) || OFF.equals(why);
	}

	private String notUploaded(RaidRecord run)
	{
		String why = notUploaded();
		return why == null && run.isPartial() ? PARTIAL_RAID : why;
	}

	private boolean isNormalWorld()
	{
		return RuneScapeProfileType.getCurrent(client) == RuneScapeProfileType.STANDARD;
	}

	/**
	 * A fight or raid started. The website only ranks what was sent right after it, so it has to know now; a second try
	 * gets past a moment without internet. When there's no ticket the kill still gets its page.
	 */
	void onStart(LiveFight fight)
	{
		if (notUploaded() == null)
		{
			askForTicket(fight, true);
		}
	}

	private void askForTicket(LiveFight fight, boolean again)
	{
		if (client.getAccountHash() == -1 || !kills.isLoggedIn())
		{
			return;
		}
		Account account = account(null, error -> log.debug("No ticket for {}: {}", fight.getName(), error));
		if (account == null)
		{
			return;
		}
		server.start(config.serverUrl(), account.secret, account.playerId, fight.getName(),
			result -> onClientThread(() -> fight.setTicket(result.getTicket())),
			error ->
			{
				log.debug("No ticket for {}: {}", fight.getName(), error);
				if (again)
				{
					onClientThread(() -> askForTicket(fight, false));
				}
			});
	}

	/** The status a new kill starts with; {@link #onKill} does the rest once it's saved. */
	String statusOfNew(KillRecord kill)
	{
		String why = notUploaded(kill);
		return why != null ? why : kill.getRaid() != null ? WAITING_FOR_RAID : UPLOADING;
	}

	void onKill(KillRecord kill)
	{
		if (notUploaded(kill) != null)
		{
			release(kill);
		}
		else if (kill.getRaid() != null)
		{
			waitingForRaid.add(kill);
		}
		else
		{
			upload(kill);
		}
	}

	String statusOfNewRun(RaidRecord run)
	{
		String why = notUploaded(run);
		return why != null ? why : UPLOADING;
	}

	/** A raid was completed: the run is uploaded, and its kills with it. */
	void onRaidCompleted(RaidRecord run)
	{
		String why = notUploaded(run);
		for (Iterator<KillRecord> it = waitingForRaid.iterator(); it.hasNext(); )
		{
			KillRecord kill = it.next();
			if (!run.getBossKills().contains(kill.getId()))
			{
				continue;
			}
			it.remove();
			kill.setRunId(run.getId());
			kill.setLive(run.getLive());
			if (run.getTeamSize() == 1)
			{
				// Damage that wasn't yours came from the room itself then, like the Wardens' siphons
				kill.setSolo(true);
			}
			if (why == null)
			{
				upload(kill);
			}
			else
			{
				kill.setRankingStatus(why);
				release(kill);
			}
		}
		onKillsChanged.run();
		if (why == null)
		{
			upload(run);
		}
	}

	/** A raid ended without being completed (left, wiped, logged out): its kills aren't uploaded. */
	void onRaidNotCompleted(String raid)
	{
		boolean changed = false;
		for (Iterator<KillRecord> it = waitingForRaid.iterator(); it.hasNext(); )
		{
			KillRecord kill = it.next();
			if (raid.equals(kill.getRaid()))
			{
				kill.setRankingStatus(RAID_NOT_COMPLETED);
				release(kill);
				it.remove();
				changed = true;
			}
		}
		if (changed)
		{
			onKillsChanged.run();
		}
	}

	/** "Upload again" on a kill. Safe to repeat: the server stores each kill id once. */
	void uploadAgain(KillRecord kill)
	{
		if (!kills.contains(kill) || !kill.isUploadFailed() || !config.uploadKills())
		{
			return;
		}
		kill.setUploadFailed(false);
		uploadSaved(kill);
	}

	/** "Send to the website" on a failed kill that was only kept here. */
	void send(KillRecord kill)
	{
		if (!kills.contains(kill) || !kill.isSendable() || !config.uploadKills())
		{
			return;
		}
		kill.setSendable(false);
		uploadSaved(kill);
	}

	private void uploadSaved(KillRecord kill)
	{
		kill.setRankingStatus(UPLOADING);
		onKillsChanged.run();
		if (kill.getTimeline() != null)
		{
			repair(kill);
			upload(kill);
			return;
		}
		timelines.load(kill.getId(), events -> onClientThread(() ->
		{
			if (kills.contains(kill))
			{
				kill.setTimeline(events);
				repair(kill);
				upload(kill);
			}
		}));
	}

	/** A kill the server refused because of a hitsplat that wasn't damage: without it, it's fine. */
	private void repair(KillRecord kill)
	{
		int removed = ImpossibleHits.removeFrom(kill);
		if (removed == 0)
		{
			return;
		}
		log.debug("Took {} damage that wasn't yours out of {}", removed, kill.getBoss());
		timelines.save(kill.getId(), kill.getTimeline());
		for (RaidRecord run : raids.snapshot())
		{
			if (run.getId() != null && run.getId().equals(kill.getRunId()))
			{
				run.setDamage(Math.max(0, run.getDamage() - removed));
				onRaidsChanged.run();
			}
		}
		onKillsChanged.run();
	}

	/** "Upload again" on a raid run: the run, and those of its kills that didn't get through either. */
	void uploadAgain(RaidRecord run)
	{
		if (!raids.contains(run) || !run.isUploadFailed() || !config.uploadKills())
		{
			return;
		}
		run.setUploadFailed(false);
		run.setRankingStatus(UPLOADING);
		onRaidsChanged.run();
		upload(run);
		killsOf(run).forEach(this::uploadAgain);
	}

	private void upload(KillRecord kill)
	{
		kill.setRankingStatus(UPLOADING);
		Account account = account(error -> failed(kill, error));
		if (account == null)
		{
			return;
		}
		if (kill.getTicket() == null && kill.getLive() != null)
		{
			kill.setTicket(kill.getLive().getTicket());
		}
		KillReport report = KillReport.from(kill, account.playerId, RuneParserPlugin.PLUGIN_VERSION,
			LuckText.hasLuck(kill, config.minAttacks()));
		report.setPlayerName(account.name);
		// Without your name it would say who you are, as the hiscores can be searched for it
		report.setExperience(account.name == null ? null : kill.getExperience());
		report.setPublishAfterMinutes(config.publishDelay().minutesFor(kill.isWilderness()));
		release(kill);
		server.submit(config.serverUrl(), account.secret, report,
			result -> onClientThread(() -> ranked(kill, result)),
			error -> onClientThread(() -> failed(kill, error)));
	}

	private void upload(RaidRecord run)
	{
		Account account = account(error -> failed(run, error));
		if (account == null)
		{
			return;
		}
		if (run.getTicket() == null && run.getLive() != null)
		{
			run.setTicket(run.getLive().getTicket());
		}
		RaidReport report = RaidReport.from(run, account.playerId, RuneParserPlugin.PLUGIN_VERSION);
		report.setPlayerName(account.name);
		report.setExperience(account.name == null ? null : run.getExperience());
		report.setPublishAfterMinutes(config.publishDelay().minutesFor(false));
		server.submitRaid(config.serverUrl(), account.secret, report,
			result -> onClientThread(() -> ranked(run, result)),
			error -> onClientThread(() -> failed(run, error)));
	}

	private void ranked(KillRecord kill, RankingResult result)
	{
		if (!kills.contains(kill))
		{
			return; // cleared, or another account logged in; that account's own list still says it was interrupted
		}
		if (result.getOverall() != null)
		{
			kill.setRankPercentile(RankingClient.percentile(result.getOverall().getPercentile()));
			kill.setRankPlayers(result.getOverall().getPlayers());
		}
		if (result.getBracket() != null)
		{
			kill.setBracketPercentile(RankingClient.percentile(result.getBracket().getPercentile()));
			kill.setBracketPlayers(result.getBracket().getPlayers());
		}
		kill.setServerKillId(result.getKillId());
		kill.setPublicAt(result.getPublicAt());
		kill.setViewKey(result.getViewKey());
		kill.setNotRanked(RankingClient.readable(result.getNotRanked()));
		kill.setWaiting(RankingClient.readable(result.getWaiting()));
		kill.setRankingStatus(null);
		onKillsChanged.run();
		if (config.chatSummary() && kill.getRaid() == null && !kill.isDied())
		{
			// Raid kills are uploaded together at the end of the run; the panel shows their ranks
			chat.killRank(kill);
		}
	}

	private void ranked(RaidRecord run, RaidRankingResult result)
	{
		if (!raids.contains(run))
		{
			return;
		}
		if (result.getOverall() != null)
		{
			run.setRankPercentile(RankingClient.percentile(result.getOverall().getPercentile()));
			run.setRankPlayers(result.getOverall().getPlayers());
		}
		run.setSplitPercentiles(RankingClient.percentiles(result.getSplits()));
		run.setServerRaidId(result.getRaidId());
		run.setPublicAt(result.getPublicAt());
		run.setViewKey(result.getViewKey());
		run.setNotRanked(RankingClient.readable(result.getNotRanked()));
		run.setWaiting(RankingClient.readable(result.getWaiting()));
		run.setRankingStatus(null);
		onRaidsChanged.run();
		if (config.chatSummary())
		{
			chat.raidRank(run);
		}
	}

	private void failed(KillRecord kill, String error)
	{
		kill.setRankingStatus("Not uploaded: " + error);
		kill.setUploadFailed(true);
		onKillsChanged.run();
	}

	private void failed(RaidRecord run, String error)
	{
		run.setRankingStatus("Not uploaded: " + error);
		run.setUploadFailed(true);
		onRaidsChanged.run();
	}

	/**
	 * "Publish now" on a hidden kill: asks the server to show it on the public site.
	 *
	 * @param onDone gets null when it worked, else what went wrong
	 */
	void publish(KillRecord kill, Consumer<String> onDone)
	{
		if (!config.uploadKills())
		{
			onDone.accept(TURN_ON_FIRST);
			return;
		}
		Account account = !kills.contains(kill) || kill.getServerKillId() == null ? null : account(onDone);
		if (account == null)
		{
			return;
		}
		server.publish(config.serverUrl(), account.secret, "kills", kill.getServerKillId(), account.playerId,
			result -> onClientThread(() ->
			{
				kill.setPublicAt(result.getPublicAt());
				onKillsChanged.run();
				onDone.accept(null);
			}),
			error -> onClientThread(() -> onDone.accept(error)));
	}

	/** "Publish now" on a hidden raid run. Its kills become public with it. */
	void publish(RaidRecord run, Consumer<String> onDone)
	{
		if (!config.uploadKills())
		{
			onDone.accept(TURN_ON_FIRST);
			return;
		}
		Account account = !raids.contains(run) || run.getServerRaidId() == null ? null : account(onDone);
		if (account == null)
		{
			return;
		}
		server.publish(config.serverUrl(), account.secret, "raids", run.getServerRaidId(), account.playerId,
			result -> onClientThread(() ->
			{
				run.setPublicAt(result.getPublicAt());
				killsOf(run).forEach(kill -> kill.setPublicAt(result.getPublicAt()));
				onKillsChanged.run();
				onRaidsChanged.run();
				onDone.accept(null);
			}),
			error -> onClientThread(() -> onDone.accept(error)));
	}

	/** "Publish all": the same for all of these in one go, as far as they're still hidden. */
	void publishAll(List<KillRecord> theseKills, List<RaidRecord> theseRuns, Consumer<String> onDone)
	{
		if (!config.uploadKills())
		{
			onDone.accept(TURN_ON_FIRST);
			return;
		}
		Map<Long, KillRecord> killsById = new LinkedHashMap<>();
		for (KillRecord kill : theseKills)
		{
			if (kills.contains(kill) && kill.getServerKillId() != null && PublishDelay.isHidden(kill.getPublicAt()))
			{
				killsById.put(kill.getServerKillId(), kill);
			}
		}
		Map<Long, RaidRecord> runsById = new LinkedHashMap<>();
		for (RaidRecord run : theseRuns)
		{
			if (raids.contains(run) && run.getServerRaidId() != null && PublishDelay.isHidden(run.getPublicAt()))
			{
				runsById.put(run.getServerRaidId(), run);
			}
		}
		if (killsById.isEmpty() && runsById.isEmpty())
		{
			onDone.accept(null);
			return;
		}
		Account account = account(onDone);
		if (account == null)
		{
			return;
		}
		server.publishAll(config.serverUrl(), account.secret, account.playerId, new ArrayList<>(killsById.keySet()),
			new ArrayList<>(runsById.keySet()),
			result -> onClientThread(() -> publishedAll(killsById, runsById, result, onDone)),
			error -> onClientThread(() -> onDone.accept(error)));
	}

	private void publishedAll(Map<Long, KillRecord> killsById, Map<Long, RaidRecord> runsById, PublishResult result, Consumer<String> onDone)
	{
		int asked = killsById.size() + runsById.size();
		killsById.keySet().retainAll(result.getKills() == null ? Collections.emptyList() : result.getKills());
		runsById.keySet().retainAll(result.getRaids() == null ? Collections.emptyList() : result.getRaids());
		killsById.values().forEach(kill -> kill.setPublicAt(result.getPublicAt()));
		for (RaidRecord run : runsById.values())
		{
			run.setPublicAt(result.getPublicAt());
			killsOf(run).forEach(kill -> kill.setPublicAt(result.getPublicAt()));
		}
		onKillsChanged.run();
		onRaidsChanged.run();
		int missing = asked - killsById.size() - runsById.size();
		onDone.accept(missing == 0 ? null : missing + " of the " + asked + (missing == 1 ? " is" : " are") + " no longer on the website");
	}

	/** Saves everything the server has about this account. */
	void downloadData(Filepath file, Runnable onDone, Consumer<String> onError)
	{
		Account account = isHere("log in to a normal world first", onError) ? account(null, onError) : null;
		if (account == null)
		{
			return;
		}
		server.downloadData(config.serverUrl(), account.secret, account.playerId, file, () -> onClientThread(onDone),
			error -> onClientThread(() -> onError.accept(error)));
	}

	/**
	 * Has the server delete everything it has about this account. The records here stay, without what the
	 * server said about them. Rankings have to be off by now, or the next kill would be uploaded again.
	 */
	void deleteData(Consumer<DeletedData> onDone, Consumer<String> onError)
	{
		List<KillRecord> theseKills = kills.snapshot();
		List<RaidRecord> theseRuns = raids.snapshot();
		if (theseKills.stream().anyMatch(kill -> UPLOADING.equals(kill.getRankingStatus()))
			|| theseRuns.stream().anyMatch(run -> UPLOADING.equals(run.getRankingStatus())))
		{
			// It could arrive after everything else is deleted
			onError.accept("a kill is still being uploaded, try again in a moment");
			return;
		}
		Account account = isHere("log in to a normal world first", onError) ? account(null, onError) : null;
		if (account == null)
		{
			return;
		}
		server.deleteData(config.serverUrl(), account.secret, account.playerId,
			result -> onClientThread(() ->
			{
				// Another account may have logged in meanwhile
				theseKills.stream().filter(kills::contains).forEach(Rankings::forgetUpload);
				theseRuns.stream().filter(raids::contains).forEach(Rankings::forgetUpload);
				onKillsChanged.run();
				onRaidsChanged.run();
				onDone.accept(result);
			}),
			error -> onClientThread(() -> onError.accept(error)));
	}

	private static void forgetUpload(KillRecord kill)
	{
		if (kill.getServerKillId() == null)
		{
			return;
		}
		kill.setServerKillId(null);
		kill.setPublicAt(null);
		kill.setViewKey(null);
		kill.setRankPercentile(null);
		kill.setRankPlayers(null);
		kill.setBracketPercentile(null);
		kill.setBracketPlayers(null);
		kill.setNotRanked(null);
		kill.setWaiting(null);
		kill.setRankingStatus(DELETED);
	}

	private static void forgetUpload(RaidRecord run)
	{
		if (run.getServerRaidId() == null)
		{
			return;
		}
		run.setServerRaidId(null);
		run.setPublicAt(null);
		run.setViewKey(null);
		run.setRankPercentile(null);
		run.setRankPlayers(null);
		run.setSplitPercentiles(null);
		run.setNotRanked(null);
		run.setWaiting(null);
		run.setRankingStatus(DELETED);
	}

	private List<KillRecord> killsOf(RaidRecord run)
	{
		List<KillRecord> of = new ArrayList<>();
		for (KillRecord kill : kills.snapshot())
		{
			if (run.getId() != null && run.getId().equals(kill.getRunId()))
			{
				of.add(kill);
			}
		}
		return of;
	}

	/** @return null when it was opened, else why not */
	String openPage(KillRecord kill)
	{
		return openPage("kill/", kill.getServerKillId(), kill.getPublicAt(), kill.getViewKey());
	}

	String openPage(RaidRecord run)
	{
		return openPage("raid/", run.getServerRaidId(), run.getPublicAt(), run.getViewKey());
	}

	private String openPage(String page, Long id, Long publicAt, String viewKey)
	{
		// While it's hidden, the link carries the key that lets you open it anyway
		String key = PublishDelay.isHidden(publicAt) && viewKey != null ? "/" + viewKey : "";
		return browse(page + id + key);
	}

	/** The rankings site's front page. */
	String openSite()
	{
		return browse(null);
	}

	private String browse(String page)
	{
		HttpUrl base = RankingClient.serverAddress(config.serverUrl());
		if (base == null)
		{
			return RankingClient.BAD_ADDRESS;
		}
		LinkBrowser.browse(base.newBuilder().fragment(page).build().toString());
		return null;
	}

	/** Who uploads: the anonymous id, the secret and the name of the account that is logged in. */
	@RequiredArgsConstructor
	private static final class Account
	{
		final String playerId;
		final String secret;
		/** Null when the player doesn't want it on the rankings: the server then hides it. */
		final String name;
	}

	/** Whether the account whose records these are is logged in on a normal world; if not, onError says so. */
	private boolean isHere(String otherWorld, Consumer<String> onError)
	{
		boolean loggedIn = client.getAccountHash() != -1 && kills.isLoggedIn();
		if (!loggedIn || !isNormalWorld())
		{
			onError.accept(loggedIn ? otherWorld : "you're not logged in");
			return false;
		}
		return true;
	}

	/** @return null when the account whose records these are can't upload now; onError then says why */
	private Account account(Consumer<String> onError)
	{
		if (!isHere("only kills on normal worlds can be uploaded", onError))
		{
			return null;
		}
		String name = config.showName() ? ownName() : null;
		if (config.showName() && name == null)
		{
			// Without it the server would hide your name on all your kills
			onError.accept("your name isn't known yet, try again");
			return null;
		}
		return account(name, onError);
	}

	private Account account(String name, Consumer<String> onError)
	{
		String secret = uploadSecret();
		if (secret == null)
		{
			onError.accept("RuneLite couldn't save this account's upload secret");
			return null;
		}
		return new Account(RankingClient.playerId(client.getAccountHash()), secret, name);
	}

	/** This account's secret, made the first time it's needed. Null when RuneLite couldn't save it. */
	String uploadSecret()
	{
		LegacyConfig.moveAccount(configManager, configManager.getRSProfileKey());
		String secret = configManager.getRSProfileConfiguration(RuneParserConfig.GROUP, SECRET_KEY);
		if (secret == null)
		{
			configManager.setRSProfileConfiguration(RuneParserConfig.GROUP, SECRET_KEY, UploadToken.newSecret());
			secret = configManager.getRSProfileConfiguration(RuneParserConfig.GROUP, SECRET_KEY);
		}
		return secret;
	}

	/** Null when the game doesn't say, e.g. right after you logged out. */
	private String ownName()
	{
		Player local = client.getLocalPlayer();
		if (local == null || local.getName() == null)
		{
			return null;
		}
		// Names can contain non-breaking spaces where the game shows a space
		String name = Text.removeTags(local.getName()).replace('\u00A0', ' ').trim();
		return name.isEmpty() ? null : name;
	}

	/** Timelines are big and saved to disk; a record doesn't have to hold on to its own for the whole session. */
	private void release(KillRecord kill)
	{
		if (timelines.isAvailable())
		{
			kill.setTimeline(null);
			kill.setLooks(null);
		}
	}

	private void onClientThread(Runnable task)
	{
		clientThread.invokeLater(() ->
		{
			if (!stopped)
			{
				task.run();
			}
		});
	}
}
