package com.runeparser;

import com.google.gson.Gson;
import com.google.inject.Provides;
import com.runeparser.calc.CalcOptions;
import com.runeparser.calc.MonsterRepository;
import com.runeparser.rank.RankingClient;
import com.runeparser.track.FightTracker;
import com.runeparser.track.ItemNames;
import com.runeparser.track.KillHistory;
import com.runeparser.track.KillRecord;
import com.runeparser.track.LoadoutCapture;
import com.runeparser.track.RaidHistory;
import com.runeparser.track.RaidRecord;
import com.runeparser.track.RaidTracker;
import com.runeparser.track.TimelineEvent;
import com.runeparser.track.TimelineRecorder;
import com.runeparser.track.TimelineStore;
import com.runeparser.ui.Icons;
import com.runeparser.ui.RuneParserPanel;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ScheduledExecutorService;
import javax.inject.Inject;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.ChatMessageType;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.events.ActorDeath;
import net.runelite.api.events.AnimationChanged;
import net.runelite.api.events.ChatMessage;
import net.runelite.api.events.GameStateChanged;
import net.runelite.api.events.GameTick;
import net.runelite.api.events.GraphicsObjectCreated;
import net.runelite.api.events.HitsplatApplied;
import net.runelite.api.events.ItemContainerChanged;
import net.runelite.api.events.NpcChanged;
import net.runelite.api.events.NpcDespawned;
import net.runelite.api.events.NpcSpawned;
import net.runelite.api.events.OverheadTextChanged;
import net.runelite.api.events.ProjectileMoved;
import net.runelite.api.events.StatChanged;
import net.runelite.api.events.VarbitChanged;
import net.runelite.api.gameval.VarPlayerID;
import net.runelite.api.gameval.VarbitID;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.chat.ChatMessageManager;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.events.RuneScapeProfileChanged;
import net.runelite.client.game.ItemManager;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.ui.ClientToolbar;
import net.runelite.client.ui.NavigationButton;
import net.runelite.client.util.Filepath;
import net.runelite.client.util.Text;
import okhttp3.OkHttpClient;

@Slf4j
@PluginDescriptor(
	name = "RuneParser",
	description = "Watch your own boss kills back tick by tick, and see what to do better next time",
	tags = {"boss", "pvm", "raids", "timeline", "replay", "dps", "damage", "prayer", "parse"},
	internalName = "runeparser"
)
public class RuneParserPlugin extends Plugin
{
	static final String PLUGIN_VERSION = "0.1";
	/** The settings the side panel shows something of. */
	private static final List<String> RANKINGS_KEYS = Arrays.asList(RuneParserConfig.UPLOAD_KEY, RuneParserConfig.SHOW_NAME_KEY,
		RuneParserConfig.PUBLISH_DELAY_KEY, RuneParserConfig.SERVER_KEY);

	@Inject
	private Client client;

	@Inject
	private ClientThread clientThread;

	@Inject
	private ItemManager itemManager;

	@Inject
	private ChatMessageManager chatMessageManager;

	@Inject
	private ClientToolbar clientToolbar;

	@Inject
	private ConfigManager configManager;

	@Inject
	private OkHttpClient okHttpClient;

	@Inject
	private Gson gson;

	@Inject
	private RuneParserConfig config;

	@Inject
	private ScheduledExecutorService executor;

	private FightTracker tracker;
	private RaidTracker raidTracker;
	private KillHistory history;
	private RaidHistory raidHistory;
	private TimelineStore timelines;
	private Rankings rankings;
	private ChatLines chat;
	private RuneParserPanel panel;
	private NavigationButton navButton;
	/** False once the plugin is stopped: work that was still queued for the client thread is skipped then. */
	private volatile boolean running;

	@Override
	protected void startUp() throws Exception
	{
		LegacyConfig.moveSettings(configManager);

		MonsterRepository monsters;
		try (InputStream in = RuneParserPlugin.class.getResourceAsStream("monsters.json"))
		{
			if (in == null)
			{
				throw new IllegalStateException("monsters.json is missing from the plugin jar");
			}
			monsters = MonsterRepository.load(gson, in);
		}
		log.debug("Loaded stats for {} boss NPC ids", monsters.size());

		timelines = new TimelineStore(timelineDirectory(), gson, executor);
		history = new KillHistory(configManager, gson);
		raidHistory = new RaidHistory(configManager, gson);
		chat = new ChatLines(chatMessageManager);
		rankings = new Rankings(client, clientThread, configManager, config, new RankingClient(okHttpClient, gson),
			monsters, timelines, history, raidHistory, chat, this::saveKills, this::saveRaids);

		ItemNames itemNames = new ItemNames(itemManager);
		tracker = new FightTracker(client, new LoadoutCapture(client, itemManager::getItemStats, itemNames),
			new TimelineRecorder(client, itemNames), monsters, this::calcOptions, this::handleKill);
		raidTracker = new RaidTracker(client, this::handleRaid, rankings::onRaidNotCompleted, tracker::onRaidCompleted,
			tracker::isRaidKillPending);
		tracker.setRaidListener(raidTracker::onRaidActivity);
		tracker.setUpdateListener(record -> onClientThread(this::saveKills));

		panel = new RuneParserPanel(new PanelActions());
		showRankingsSettings();
		navButton = NavigationButton.builder()
			.tooltip("RuneParser")
			.icon(Icons.parseBars())
			.priority(8)
			.panel(panel)
			.build();
		clientToolbar.addNavigation(navButton);

		running = true;
		onClientThread(this::loadHistory);
	}

	@Override
	protected void shutDown()
	{
		running = false;
		// Kills waiting for a raid stay saved; they're marked as not completed the next time they're loaded
		rankings.stop();
		clientToolbar.removeNavigation(navButton);
		navButton = null;
	}

	/** Null when RuneLite can't give the plugin a folder; timelines are then only kept until you log out. */
	private Filepath timelineDirectory()
	{
		try
		{
			return getPluginDirectory().joinSegment("timelines");
		}
		catch (IOException e)
		{
			log.warn("No plugin data folder; kill timelines won't be saved", e);
			return null;
		}
	}

	private void onClientThread(Runnable task)
	{
		clientThread.invokeLater(() ->
		{
			if (running)
			{
				task.run();
			}
		});
	}

	@Provides
	RuneParserConfig provideConfig(ConfigManager configManager)
	{
		return configManager.getConfig(RuneParserConfig.class);
	}

	@Subscribe
	public void onConfigChanged(ConfigChanged event)
	{
		if (RuneParserConfig.GROUP.equals(event.getGroup()) && RANKINGS_KEYS.contains(event.getKey()))
		{
			showRankingsSettings();
		}
	}

	private void showRankingsSettings()
	{
		panel.setRankings(config.uploadKills(), config.showName(), config.publishDelay(),
			RankingClient.serverAddress(config.serverUrl()) != null);
	}

	@Subscribe
	public void onRuneScapeProfileChanged(RuneScapeProfileChanged event)
	{
		// What the last account finished just before it logged out still goes into its own list
		tracker.finishEnded();
		raidTracker.finishCompleted();
		loadHistory();
	}

	@Subscribe
	public void onGameStateChanged(GameStateChanged event)
	{
		GameState state = event.getGameState();
		if (state == GameState.LOGIN_SCREEN || state == GameState.HOPPING)
		{
			tracker.reset();
			raidTracker.reset();
		}
	}

	@Subscribe
	public void onAnimationChanged(AnimationChanged event)
	{
		tracker.onAnimationChanged(event.getActor());
	}

	@Subscribe
	public void onOverheadTextChanged(OverheadTextChanged event)
	{
		tracker.onOverheadText(event.getActor(), event.getOverheadText());
	}

	@Subscribe
	public void onProjectileMoved(ProjectileMoved event)
	{
		tracker.onProjectile(event.getProjectile());
	}

	@Subscribe
	public void onGraphicsObjectCreated(GraphicsObjectCreated event)
	{
		tracker.onGraphicsObject(event.getGraphicsObject());
	}

	@Subscribe
	public void onStatChanged(StatChanged event)
	{
		tracker.onStatChanged(event.getSkill(), event.getBoostedLevel(), event.getLevel(), event.getXp());
	}

	@Subscribe
	public void onHitsplatApplied(HitsplatApplied event)
	{
		tracker.onHitsplat(event.getActor(), event.getHitsplat());
	}

	@Subscribe
	public void onVarbitChanged(VarbitChanged event)
	{
		if (event.getVarpId() == VarPlayerID.SA_ENERGY)
		{
			tracker.onSpecialEnergyChanged(client.getVarpValue(VarPlayerID.SA_ENERGY));
		}
		if (event.getVarbitId() != -1)
		{
			tracker.onVarbitChanged(event.getVarbitId(), event.getValue());
		}
	}

	@Subscribe
	public void onItemContainerChanged(ItemContainerChanged event)
	{
		tracker.onItemContainerChanged(event.getContainerId(), event.getItemContainer());
	}

	@Subscribe
	public void onGameTick(GameTick event)
	{
		tracker.onGameTick();
		raidTracker.onGameTick();
	}

	@Subscribe
	public void onNpcSpawned(NpcSpawned event)
	{
		tracker.onNpcSpawned(event.getNpc());
	}

	@Subscribe
	public void onNpcChanged(NpcChanged event)
	{
		tracker.onNpcChanged(event.getNpc());
	}

	@Subscribe
	public void onNpcDespawned(NpcDespawned event)
	{
		tracker.onNpcDespawned(event.getNpc());
	}

	@Subscribe
	public void onActorDeath(ActorDeath event)
	{
		if (event.getActor() == client.getLocalPlayer())
		{
			tracker.onLocalPlayerDeath();
		}
	}

	@Subscribe
	public void onChatMessage(ChatMessage event)
	{
		tracker.onChatMessage(event.getType(), event.getMessage());
		if (event.getType() == ChatMessageType.GAMEMESSAGE || event.getType() == ChatMessageType.FRIENDSCHATNOTIFICATION)
		{
			raidTracker.onChatMessage(Text.removeTags(event.getMessage()));
		}
	}

	private CalcOptions calcOptions()
	{
		return CalcOptions.builder()
			.onSlayerTask(config.onSlayerTask())
			.kandarinHardDiary(client.getVarbitValue(VarbitID.KANDARIN_DIARY_HARD_COMPLETE) == 1)
			.blowpipeDartStrength(config.blowpipeDart().getRangedStrength())
			// 0 outside ToA; only ToA monsters use it
			.toaRaidLevel(client.getVarbitValue(VarbitID.TOA_CLIENT_RAID_LEVEL))
			.build();
	}

	private void loadHistory()
	{
		history.load();
		raidHistory.load();
		rankings.settleInterrupted();
		for (KillRecord record : history.snapshot())
		{
			// Bosses killed before count as bosses even if they aren't in the stats table
			tracker.learnBoss(record.getBoss());
		}
		panel.setLoggedIn(history.isLoggedIn());
		showRecords();
	}

	private void showRecords()
	{
		panel.setRecords(history.snapshot());
		panel.setRaids(raidHistory.snapshot());
	}

	private void saveKills()
	{
		history.save();
		panel.setRecords(history.snapshot());
	}

	private void saveRaids()
	{
		raidHistory.save();
		panel.setRaids(raidHistory.snapshot());
	}

	private void handleKill(KillRecord record)
	{
		if (record.getRaid() != null)
		{
			raidTracker.onBossKill(record);
		}
		if (record.getDamage() <= 0)
		{
			return;
		}

		record.setRankingStatus(rankings.statusOfNew(record));
		timelines.save(record.getId(), record.getTimeline());
		timelines.delete(history.add(record, config.historySize()));
		panel.setRecords(history.snapshot());

		if (config.chatSummary())
		{
			chat.killSummary(record, config.minAttacks());
		}
		rankings.onKill(record);
		if (!config.uploadKills()
			&& configManager.getConfiguration(RuneParserConfig.GROUP, RuneParserConfig.RANKINGS_HINT_KEY) == null)
		{
			configManager.setConfiguration(RuneParserConfig.GROUP, RuneParserConfig.RANKINGS_HINT_KEY, true);
			chat.rankingsHint();
		}
	}

	private void handleRaid(RaidRecord record)
	{
		record.setRankingStatus(rankings.statusOfNewRun(record));
		raidHistory.add(record);
		panel.setRaids(raidHistory.snapshot());
		if (config.chatSummary())
		{
			chat.raidSummary(record);
		}
		rankings.onRaidCompleted(record);
	}

	/** What the side panel's buttons do. They're clicked on the Swing thread; the work belongs on the client's. */
	private final class PanelActions implements RuneParserPanel.Actions
	{
		private static final String OPEN_FAILED = "Could not open the website";
		private static final String PUBLISH_FAILED = "Could not publish it";

		@Override
		public void clearHistory()
		{
			onClientThread(() ->
			{
				rankings.forgetWaiting();
				timelines.delete(history.clear());
				raidHistory.clear();
				showRecords();
			});
		}

		@Override
		public void downloadData(Filepath file)
		{
			panel.setDataBusy(true);
			onClientThread(() -> rankings.downloadData(file,
				() ->
				{
					panel.setDataBusy(false);
					panel.showMessage("Everything the website has about you is in " + file.getFileName() + ".");
				},
				error ->
				{
					panel.setDataBusy(false);
					panel.showProblem("Could not download your data", error);
				}));
		}

		@Override
		public void deleteData()
		{
			panel.setDataBusy(true);
			onClientThread(() ->
			{
				// Off before the server is asked, so nothing new arrives once it has deleted everything
				boolean wereOn = config.uploadKills();
				configManager.setConfiguration(RuneParserConfig.GROUP, RuneParserConfig.UPLOAD_KEY, false);
				rankings.deleteData(
					deleted ->
					{
						panel.setDataBusy(false);
						panel.showMessage(RuneParserPanel.deletedText(deleted));
					},
					error ->
					{
						configManager.setConfiguration(RuneParserConfig.GROUP, RuneParserConfig.UPLOAD_KEY, wereOn);
						panel.setDataBusy(false);
						panel.showProblem("Deleting your data didn't work", error);
					});
			});
		}

		@Override
		public void enableRankings(boolean showName)
		{
			// Also when it's off: a name that was shown before isn't sent again without being asked for
			configManager.setConfiguration(RuneParserConfig.GROUP, RuneParserConfig.SHOW_NAME_KEY, showName);
			configManager.setConfiguration(RuneParserConfig.GROUP, RuneParserConfig.UPLOAD_KEY, true);
		}

		@Override
		public void open(KillRecord record)
		{
			List<TimelineEvent> timeline = record.getTimeline();
			if (timeline != null)
			{
				panel.showTimeline(record, timeline);
			}
			else
			{
				timelines.load(record.getId(), events -> panel.showTimeline(record, events));
			}
		}

		@Override
		public void openSite()
		{
			panel.showProblem(OPEN_FAILED, rankings.openSite());
		}

		@Override
		public void openPage(KillRecord record)
		{
			panel.showProblem(OPEN_FAILED, rankings.openPage(record));
		}

		@Override
		public void openPage(RaidRecord record)
		{
			panel.showProblem(OPEN_FAILED, rankings.openPage(record));
		}

		@Override
		public void publish(KillRecord record)
		{
			onClientThread(() -> rankings.publish(record, error ->
			{
				panel.refresh(record);
				panel.showProblem(PUBLISH_FAILED, error);
			}));
		}

		@Override
		public void publish(RaidRecord record)
		{
			onClientThread(() -> rankings.publish(record, error ->
			{
				panel.refresh(record);
				panel.showProblem(PUBLISH_FAILED, error);
			}));
		}

		@Override
		public void uploadAgain(KillRecord record)
		{
			onClientThread(() -> rankings.uploadAgain(record));
		}

		@Override
		public void uploadAgain(RaidRecord record)
		{
			onClientThread(() -> rankings.uploadAgain(record));
		}
	}
}
